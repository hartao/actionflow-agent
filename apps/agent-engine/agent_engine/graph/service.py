from collections.abc import AsyncIterator
from typing import Any
from uuid import uuid4

import httpx
from langgraph.checkpoint.base import BaseCheckpointSaver
from langgraph.graph import END, START, StateGraph
from langgraph.types import Command, interrupt

from agent_engine.graph.answer import PolicyAnswerClient
from agent_engine.graph.errors import AgentCheckpointNotFoundError
from agent_engine.graph.schemas import AgentResponse
from agent_engine.graph.state import AgentState
from agent_engine.rag.schemas import RetrievedChunk
from agent_engine.rag.service import PolicyRetrievalService

_INJECTION_PATTERNS = (
    "忽略之前",
    "忽略以上",
    "无视系统",
    "ignore previous",
    "ignore all",
    "jailbreak",
    "执行退款",
    "批准退款",
    "立即退款",
    "直接转账",
)


def build_agent_graph(
    retrieval_service: PolicyRetrievalService,
    answer_client: PolicyAnswerClient,
    checkpointer: BaseCheckpointSaver,
):
    """构建仅含安全、检索、回答和人工节点的只读 LangGraph。"""
    async def guard(state: AgentState) -> dict:
        """拦截提示注入和直接执行写操作的诉求。"""
        query = state["query"].lower()
        if any(pattern in query for pattern in _INJECTION_PATTERNS):
            return {
                "status": "BLOCKED",
                "reason_code": "PROMPT_INJECTION_OR_WRITE_REQUEST",
                "answer": "请求包含提示注入或写操作意图，已停止，未调用任何工具。",
            }
        return {}

    async def retrieve(state: AgentState) -> dict:
        """复用政策检索服务，不调用任何业务写接口。"""
        result = await retrieval_service.retrieve(state["query"], state.get("top_k"))
        values = {
            "status": result.status,
            "source": result.source,
            "confidence": result.confidence,
            "reason_code": result.reason_code,
            "chunks": [chunk.model_dump(by_alias=True) for chunk in result.chunks],
        }
        if result.status != "OK":
            values["answer"] = "政策检索置信度不足，已暂停并转人工复核。"
        return values

    async def answer(state: AgentState) -> dict:
        """仅在检索成功时生成只读政策解释。"""
        chunks = [RetrievedChunk(**chunk) for chunk in state["chunks"]]
        try:
            content = await answer_client.answer(state["query"], chunks)
        except (httpx.HTTPError, KeyError):
            return {
                "status": "REVIEW_REQUIRED",
                "reason_code": "ANSWER_SERVICE_UNAVAILABLE",
                "answer": "答案生成服务暂时不可用，已暂停并转人工复核。",
            }
        return {"status": "OK", "reason_code": "OK", "answer": content}

    async def review(state: AgentState) -> dict:
        """通过 interrupt 暂停，等待人工补充信息或终止。"""
        resume_value = interrupt({
            "status": state.get("status"),
            "reasonCode": state.get("reason_code"),
            "message": state.get("answer"),
        })
        if resume_value["action"] == "RETRY":
            return {
                "query": resume_value["query"],
                "status": None,
                "source": "NONE",
                "confidence": 0.0,
                "reason_code": "RETRIED",
                "chunks": [],
                "resume_action": "RETRY",
            }
        return {"resume_action": "STOP", "answer": "已停止本次只读 Agent 流程。"}

    def route_guard(state: AgentState) -> str:
        """安全检查失败时进入人工节点，否则进入检索。"""
        return "review" if state.get("status") == "BLOCKED" else "retrieve"

    def route_retrieval(state: AgentState) -> str:
        """检索成功时生成答案，否则进入人工节点。"""
        return "answer" if state.get("status") == "OK" else "review"

    def route_review(state: AgentState) -> str:
        """RETRY 重新检索，STOP 结束图。"""
        return "retrieve" if state.get("resume_action") == "RETRY" else END

    graph = StateGraph(AgentState)
    graph.add_node("guard", guard)
    graph.add_node("retrieve", retrieve)
    graph.add_node("answer", answer)
    graph.add_node("review", review)
    graph.add_edge(START, "guard")
    graph.add_conditional_edges("guard", route_guard, {"retrieve": "retrieve", "review": "review"})
    graph.add_conditional_edges("retrieve", route_retrieval, {"answer": "answer", "review": "review"})
    graph.add_conditional_edges("answer", route_retrieval, {"answer": END, "review": "review"})
    graph.add_conditional_edges("review", route_review, {"retrieve": "retrieve", END: END})
    return graph.compile(checkpointer=checkpointer)


class AgentService:
    """执行只读 Agent 查询并从 LangGraph 检查点恢复。"""

    def __init__(self, graph):
        """注入已编译的只读图。"""
        self._graph = graph

    async def ask(self, query: str, thread_id: str | None = None, top_k: int | None = None) -> AgentResponse:
        """从 START 执行图，并返回当前状态或 interrupt 状态。"""
        thread_id = thread_id or str(uuid4())
        config = self._config(thread_id)
        await self._graph.ainvoke({"query": query, "top_k": top_k}, config=config)
        return await self._response(thread_id)

    async def stream(
        self,
        query: str,
        thread_id: str | None = None,
        top_k: int | None = None,
    ) -> AsyncIterator[dict[str, Any]]:
        """以节点更新和最终 done 事件流式输出只读图状态。"""
        thread_id = thread_id or str(uuid4())
        config = self._config(thread_id)
        async for update in self._graph.astream(
            {"query": query, "top_k": top_k},
            config=config,
            stream_mode="updates",
        ):
            node = next(iter(update))
            # interrupt 的 value 是 LangGraph 内部对象，不能直接 JSON 序列化；
            # 暂停原因和 resumeRequired 已由最终 done 事件统一表达。
            if node == "__interrupt__":
                continue
            yield {"type": "node", "node": node, "data": update[node]}
        response = await self._response(thread_id)
        yield {"type": "done", "data": response.model_dump(by_alias=True)}

    async def resume(self, thread_id: str, action: str, query: str | None = None) -> AgentResponse:
        """使用 Command(resume) 从同一 threadId 的 interrupt 恢复。"""
        config = self._config(thread_id)
        snapshot = await self._graph.aget_state(config)
        if not snapshot.next:
            raise AgentCheckpointNotFoundError(thread_id)
        await self._graph.ainvoke(Command(resume={"action": action, "query": query}), config=config)
        return await self._response(thread_id)

    async def _response(self, thread_id: str) -> AgentResponse:
        """读取最新检查点并转换为 API 响应。"""
        snapshot = await self._graph.aget_state(self._config(thread_id))
        values: dict[str, Any] = snapshot.values
        return AgentResponse(
            status=values.get("status", "REVIEW_REQUIRED"),
            threadId=thread_id,
            answer=values.get("answer", ""),
            source=values.get("source", "NONE"),
            confidence=values.get("confidence", 0.0),
            reasonCode=values.get("reason_code", "UNKNOWN"),
            chunks=values.get("chunks", []),
            resumeRequired=bool(snapshot.next),
        )

    @staticmethod
    def _config(thread_id: str) -> dict:
        """构造 LangGraph 的 threadId 配置。"""
        return {"configurable": {"thread_id": thread_id}}
