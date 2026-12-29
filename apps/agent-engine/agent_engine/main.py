import asyncio
import json
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager

from fastapi import Depends, FastAPI, Request
from fastapi.responses import JSONResponse, StreamingResponse
from langgraph.checkpoint.postgres.aio import AsyncPostgresSaver

from agent_engine.config import Settings
from agent_engine.fastpath.core_api import CoreApiClient, CoreApiGateway
from agent_engine.fastpath.errors import CoreApiError, CoreApiUnavailableError
from agent_engine.fastpath.schemas import FastPathQuery
from agent_engine.fastpath.service import FastPathService
from agent_engine.graph.answer import PolicyAnswerClient
from agent_engine.graph.errors import AgentCheckpointNotFoundError
from agent_engine.graph.schemas import AgentQuery, AgentResponse, AgentResumeRequest
from agent_engine.refund.schemas import GuardedRefundRequest, GuardedRefundResponse
from agent_engine.refund.service import GuardedRefundService
from agent_engine.tools.schemas import ToolSelectionRequest, ToolSelectionResponse, SelectedToolResponse
from harness.topk import ToolSelector
from agent_engine.graph.service import AgentService, build_agent_graph
from agent_engine.rag.embeddings import EmbeddingClient
from agent_engine.rag.errors import EmbeddingDimensionError, RetrievalUnavailableError
from agent_engine.rag.repository import PostgresPolicyRepository
from agent_engine.rag.schemas import RetrievalQuery, RetrievalResponse
from harness.audit import PostgresAuditRepository
from agent_engine.rag.service import PolicyRetrievalService


@asynccontextmanager
async def lifespan(app: FastAPI):
    """创建共享客户端，并在停止时关闭检索与检查点资源。"""
    app.state.settings = Settings()
    app.state.agent_init_lock = asyncio.Lock()
    app.state.core_api_gateway = CoreApiClient(app.state.settings)
    yield
    await app.state.core_api_gateway.close()
    if getattr(app.state, "agent_answer_client", None) is not None:
        await app.state.agent_answer_client.close()
    if hasattr(app.state, "agent_saver_context"):
        await app.state.agent_saver_context.__aexit__(None, None, None)
    if getattr(app.state, "guarded_audit_repository", None) is not None:
        await app.state.guarded_audit_repository.close()
    if getattr(app.state, "embedding_client", None) is not None:
        await app.state.embedding_client.close()
    if hasattr(app.state, "policy_repository"):
        await app.state.policy_repository.close()


app = FastAPI(title="ActionFlow Agent Engine", lifespan=lifespan)


def get_core_api_gateway(request: Request) -> CoreApiGateway:
    """从应用状态取得只读 Java 客户端，便于测试替换。"""
    return request.app.state.core_api_gateway


def get_policy_retrieval_service(request: Request) -> PolicyRetrievalService:
    """延迟创建检索服务，避免非检索测试依赖 PostgreSQL。"""
    if not hasattr(request.app.state, "policy_retrieval_service"):
        settings = request.app.state.settings
        repository = PostgresPolicyRepository(settings)
        embedding_client = None
        if settings.openai_base_url and settings.openai_embedding_model:
            embedding_client = EmbeddingClient(settings)
        request.app.state.policy_repository = repository
        request.app.state.embedding_client = embedding_client
        request.app.state.policy_retrieval_service = PolicyRetrievalService(
            repository=repository,
            embedding_client=embedding_client,
            vector_threshold=settings.retrieval_vector_threshold,
            default_top_k=settings.retrieval_top_k,
        )
    return request.app.state.policy_retrieval_service


async def get_agent_service(request: Request) -> AgentService:
    """延迟初始化只读图和 PostgreSQL Checkpointer，并避免并发重复初始化。"""
    if not hasattr(request.app.state, "agent_service"):
        async with request.app.state.agent_init_lock:
            if not hasattr(request.app.state, "agent_service"):
                settings = request.app.state.settings
                retrieval_service = get_policy_retrieval_service(request)
                answer_client = PolicyAnswerClient(settings)
                saver_context = AsyncPostgresSaver.from_conn_string(settings.postgres_dsn)
                try:
                    saver = await saver_context.__aenter__()
                    await saver.setup()
                except Exception:
                    await saver_context.__aexit__(None, None, None)
                    await answer_client.close()
                    raise
                request.app.state.agent_answer_client = answer_client
                request.app.state.agent_saver_context = saver_context
                request.app.state.agent_service = AgentService(
                    build_agent_graph(retrieval_service, answer_client, saver)
                )
    return request.app.state.agent_service


def get_guarded_refund_service(request: Request) -> GuardedRefundService:
    """延迟创建带真实审计的退款护栏服务。"""
    if not hasattr(request.app.state, "guarded_refund_service"):
        audit = PostgresAuditRepository(request.app.state.settings)
        request.app.state.guarded_audit_repository = audit
        request.app.state.guarded_refund_service = GuardedRefundService(
            get_core_api_gateway(request),
            get_policy_retrieval_service(request),
            audit,
        )
    return request.app.state.guarded_refund_service

def get_tool_selector() -> ToolSelector:
    """返回受控工具目录的 Top-K 选择器。"""
    return ToolSelector()

@app.get("/health")
async def health() -> dict:
    """返回 Python 编排服务健康状态。"""
    return {"status": "UP", "service": "agent-engine"}


@app.post("/api/fast-path/query")
async def fast_path_query(
    query: FastPathQuery,
    gateway: CoreApiGateway = Depends(get_core_api_gateway),
) -> dict:
    """处理确定性订单或退款进度查询，不进入 Agent 循环。"""
    return await FastPathService(gateway).query(query)


@app.post("/api/retrieval/query", response_model=RetrievalResponse)
async def retrieval_query(
    query: RetrievalQuery,
    service: PolicyRetrievalService = Depends(get_policy_retrieval_service),
) -> RetrievalResponse:
    """执行向量优先、中文关键词兜底的政策检索。"""
    return await service.retrieve(query.query, query.top_k)


@app.post("/api/agent/query", response_model=AgentResponse)
async def agent_query(
    query: AgentQuery,
    service: AgentService = Depends(get_agent_service),
) -> AgentResponse:
    """执行只读 Agent 图，低置信度或注入时暂停并转人工。"""
    return await service.ask(query.query, query.thread_id, query.top_k)


@app.post("/api/agent/stream")
async def agent_stream(
    query: AgentQuery,
    service: AgentService = Depends(get_agent_service),
) -> StreamingResponse:
    """以 SSE 推送图节点更新和最终状态，不承诺模型 Token 流。"""

    async def generate() -> AsyncIterator[str]:
        """将节点事件格式化为 SSE data 行。"""
        async for event in service.stream(query.query, query.thread_id, query.top_k):
            yield f"event: {event['type']}\n"
            yield f"data: {json.dumps(event, ensure_ascii=False)}\n\n"

    return StreamingResponse(
        generate(),
        media_type="text/event-stream",
        headers={"Cache-Control": "no-cache", "X-Accel-Buffering": "no"},
    )


@app.post("/api/agent/threads/{thread_id}/resume", response_model=AgentResponse)
async def resume_agent(
    thread_id: str,
    request: AgentResumeRequest,
    service: AgentService = Depends(get_agent_service),
) -> AgentResponse:
    """从指定 threadId 的 interrupt 检查点恢复。"""
    return await service.resume(thread_id, request.action, request.query)


@app.post("/api/guarded-refunds/apply", response_model=GuardedRefundResponse)
async def guarded_refund_apply(
    request: GuardedRefundRequest,
    service: GuardedRefundService = Depends(get_guarded_refund_service),
) -> GuardedRefundResponse:
    """通过政策检索和 Harness 执行退款或人工降级。"""
    return await service.apply(request)

@app.post("/api/tools/select", response_model=ToolSelectionResponse)
async def select_tools(request: ToolSelectionRequest) -> ToolSelectionResponse:
    """按意图选择工具，并保留权限、政策和人工兜底。"""
    selection = get_tool_selector().select(
        request.intent,
        request.query,
        request.top_k,
        set(request.allowed_tools) if request.allowed_tools is not None else None,
    )
    return ToolSelectionResponse(
        intent=selection.intent,
        tools=[SelectedToolResponse(name=tool.name, score=tool.score, required=tool.required) for tool in selection.tools],
        requiredTools=list(selection.required_tools),
        truncated=selection.truncated,
        candidatesConsidered=selection.candidates_considered,
    )

@app.exception_handler(CoreApiError)
async def handle_core_api_error(_: Request, exception: CoreApiError) -> JSONResponse:
    """透传 Java 已脱敏的业务错误。"""
    return JSONResponse(status_code=exception.status_code, content=exception.payload)


@app.exception_handler(CoreApiUnavailableError)
async def handle_core_api_unavailable(_: Request, __: CoreApiUnavailableError) -> JSONResponse:
    """Java 不可用时返回统一且不泄露内部配置的 503。"""
    return JSONResponse(
        status_code=503,
        content={"code": "CORE_API_UNAVAILABLE", "message": "Core API is unavailable"},
    )


@app.exception_handler(EmbeddingDimensionError)
async def handle_embedding_dimension_error(_: Request, exception: EmbeddingDimensionError) -> JSONResponse:
    """明确报告向量维度不匹配，避免静默写错表结构。"""
    return JSONResponse(
        status_code=503,
        content={
            "code": "EMBEDDING_DIMENSION_MISMATCH",
            "message": "Embedding dimension does not match policy schema",
            "expected": exception.expected,
            "actual": exception.actual,
        },
    )


@app.exception_handler(RetrievalUnavailableError)
async def handle_retrieval_unavailable(_: Request, __: RetrievalUnavailableError) -> JSONResponse:
    """PostgreSQL 检索不可用时返回脱敏 503。"""
    return JSONResponse(
        status_code=503,
        content={"code": "RETRIEVAL_UNAVAILABLE", "message": "Policy retrieval is unavailable"},
    )


@app.exception_handler(AgentCheckpointNotFoundError)
async def handle_checkpoint_not_found(_: Request, __: AgentCheckpointNotFoundError) -> JSONResponse:
    """指定 threadId 没有可恢复检查点时返回 404。"""
    return JSONResponse(
        status_code=404,
        content={"code": "AGENT_CHECKPOINT_NOT_FOUND", "message": "Agent checkpoint not found"},
    )
