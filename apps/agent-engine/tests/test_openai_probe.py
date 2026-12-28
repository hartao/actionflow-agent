import httpx

from agent_engine.config import Settings
from agent_engine.rag.openai_probe import OpenAIProbe


def settings() -> Settings:
    """返回仅用于测试的 OpenAI 兼容配置。"""
    return Settings(
        openai_base_url="http://llm.test",
        openai_api_key="test-key",
        openai_chat_model="test-chat",
        openai_embedding_model="test-embedding",
    )


def test_probe_parses_chat_tool_call_and_embedding_dimension():
    """验证三种兼容响应的解析和真实向量长度读取。"""
    def handler(request: httpx.Request) -> httpx.Response:
        """按请求路径返回模拟 chat、工具调用或向量响应。"""
        if request.url.path == "/embeddings":
            return httpx.Response(200, json={"data": [{"embedding": [0.1, 0.2, 0.3]}]})
        if b"tools" in request.content:
            return httpx.Response(
                200,
                json={"choices": [{"message": {"tool_calls": [{"function": {"name": "get_order_status"}}]}}]},
            )
        return httpx.Response(200, json={"choices": [{"message": {"content": "OK"}}]})

    probe = OpenAIProbe(settings(), transport=httpx.MockTransport(handler))
    try:
        assert probe.check_chat() is True
        assert probe.check_tool_calling() is True
        assert probe.check_embedding_dimension() == 3
    finally:
        probe.close()
