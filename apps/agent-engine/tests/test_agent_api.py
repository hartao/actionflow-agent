from fastapi.testclient import TestClient

from agent_engine.graph.errors import AgentCheckpointNotFoundError
from agent_engine.graph.schemas import AgentResponse
from agent_engine.main import app, get_agent_service


class FakeAgentService:
    """记录 Agent API 入参并返回固定状态。"""

    def __init__(self):
        """初始化调用记录和可选异常。"""
        self.ask_args = None
        self.resume_args = None
        self.error = None

    async def ask(self, query, thread_id=None, top_k=None):
        """记录查询并返回 OK。"""
        self.ask_args = (query, thread_id, top_k)
        return AgentResponse(
            status="OK",
            threadId=thread_id or "generated-thread",
            answer="只读回答",
            source="VECTOR",
            confidence=0.9,
            reasonCode="OK",
            chunks=[],
            resumeRequired=False,
        )

    async def resume(self, thread_id, action, query=None):
        """记录恢复参数，并按需抛出检查点异常。"""
        self.resume_args = (thread_id, action, query)
        if self.error:
            raise self.error
        return AgentResponse(
            status="REVIEW_REQUIRED",
            threadId=thread_id,
            answer="已停止",
            source="NONE",
            confidence=0.0,
            reasonCode="STOPPED",
            chunks=[],
            resumeRequired=False,
        )


def test_agent_query_maps_request():
    """Agent 查询 API 正确映射 query、threadId 和 topK。"""
    fake = FakeAgentService()
    app.dependency_overrides[get_agent_service] = lambda: fake
    with TestClient(app) as client:
        response = client.post(
            "/api/agent/query",
            json={"query": "七天无理由退货", "threadId": "thread-api", "topK": 2},
        )
    app.dependency_overrides.clear()
    assert response.status_code == 200
    assert response.json()["status"] == "OK"
    assert fake.ask_args == ("七天无理由退货", "thread-api", 2)


def test_agent_resume_maps_thread_and_action():
    """恢复 API 正确传递 threadId、action 和 query。"""
    fake = FakeAgentService()
    app.dependency_overrides[get_agent_service] = lambda: fake
    with TestClient(app) as client:
        response = client.post(
            "/api/agent/threads/thread-api/resume",
            json={"action": "STOP"},
        )
    app.dependency_overrides.clear()
    assert response.status_code == 200
    assert response.json()["resumeRequired"] is False
    assert fake.resume_args == ("thread-api", "STOP", None)


def test_missing_checkpoint_returns_404():
    """不存在的检查点返回统一 404。"""
    fake = FakeAgentService()
    fake.error = AgentCheckpointNotFoundError("missing")
    app.dependency_overrides[get_agent_service] = lambda: fake
    with TestClient(app) as client:
        response = client.post("/api/agent/threads/missing/resume", json={"action": "STOP"})
    app.dependency_overrides.clear()
    assert response.status_code == 404
    assert response.json()["code"] == "AGENT_CHECKPOINT_NOT_FOUND"

def test_agent_stream_endpoint_returns_sse():
    """SSE 端点输出 node/done 事件行。"""

    class FakeStreamService:
        """提供固定节点和完成事件。"""

        async def stream(self, query, thread_id=None, top_k=None):
            """返回一个节点事件和一个完成事件。"""
            yield {"type": "node", "node": "retrieve", "data": {"status": "OK"}}
            yield {"type": "done", "data": {"status": "OK"}}

    app.dependency_overrides[get_agent_service] = lambda: FakeStreamService()
    with TestClient(app) as client:
        with client.stream("POST", "/api/agent/stream", json={"query": "七天无理由退货", "threadId": "thread-sse"}) as response:
            body = "".join(response.iter_text())
    app.dependency_overrides.clear()
    assert response.status_code == 200
    assert "event: node" in body
    assert "event: done" in body
    assert response.headers["content-type"].startswith("text/event-stream")
    assert response.headers["cache-control"] == "no-cache"
