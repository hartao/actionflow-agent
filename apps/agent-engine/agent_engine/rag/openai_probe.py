import json
from dataclasses import dataclass

import httpx

from agent_engine.config import Settings


@dataclass(frozen=True)
class ProbeReport:
    """OpenAI 兼容端点的非敏感探测结果。"""

    chat_ok: bool
    tool_calling_ok: bool
    embedding_dimension: int
    embedding_model: str


class OpenAIProbe:
    """验证 chat、tool_calling 和 embedding 维度，不输出凭据或原文。"""

    def __init__(self, settings: Settings, transport: httpx.BaseTransport | None = None):
        """初始化兼容端点、模型名称和共享 HTTP 客户端。"""
        self._chat_model = settings.openai_chat_model
        self._embedding_model = settings.openai_embedding_model
        self._client = httpx.Client(
            base_url=settings.openai_base_url.rstrip("/"),
            headers={"Authorization": f"Bearer {settings.openai_api_key.get_secret_value()}"},
            timeout=settings.openai_timeout_seconds,
            transport=transport,
        )

    def close(self) -> None:
        """关闭探测 HTTP 连接池。"""
        self._client.close()

    def check_chat(self) -> bool:
        """检查基本聊天补全是否返回有效 choices。"""
        payload = self._post_chat(
            {
                "model": self._chat_model,
                "messages": [{"role": "user", "content": "Reply with OK only."}],
                "temperature": 0,
                "max_tokens": 16,
            }
        )
        return bool(payload.get("choices"))

    def check_tool_calling(self) -> bool:
        """检查模型是否能按工具 schema 发起函数调用。"""
        payload = self._post_chat(
            {
                "model": self._chat_model,
                "messages": [{"role": "user", "content": "Call get_order_status for AF-DEMO-10001."}],
                "tools": [
                    {
                        "type": "function",
                        "function": {
                            "name": "get_order_status",
                            "description": "Read order status by order number",
                            "parameters": {
                                "type": "object",
                                "properties": {"order_no": {"type": "string"}},
                                "required": ["order_no"],
                                "additionalProperties": False,
                            },
                        },
                    }
                ],
                "tool_choice": "auto",
                "temperature": 0,
                "max_tokens": 128,
            }
        )
        message = payload["choices"][0]["message"]
        return bool(message.get("tool_calls"))

    def check_embedding_dimension(self) -> int:
        """调用 embeddings 并返回真实向量长度。"""
        response = self._client.post(
            "/embeddings",
            json={"model": self._embedding_model, "input": "ActionFlow embedding dimension probe"},
        )
        self._raise_for_status(response, "embeddings")
        payload = response.json()
        return len(payload["data"][0]["embedding"])

    def _post_chat(self, request: dict) -> dict:
        """调用 chat/completions 并检查 HTTP 状态。"""
        response = self._client.post("/chat/completions", json=request)
        self._raise_for_status(response, "chat/completions")
        return response.json()

    @staticmethod
    def _raise_for_status(response: httpx.Response, operation: str) -> None:
        """仅暴露操作名和 HTTP 状态，避免错误响应泄露敏感信息。"""
        if response.is_error:
            raise RuntimeError(f"{operation} failed with HTTP {response.status_code}")


def main() -> None:
    """执行全部探测并只输出布尔状态和向量维度。"""
    probe = OpenAIProbe(Settings())
    try:
        report = ProbeReport(
            chat_ok=probe.check_chat(),
            tool_calling_ok=probe.check_tool_calling(),
            embedding_dimension=probe.check_embedding_dimension(),
            embedding_model=probe._embedding_model,
        )
        print(json.dumps(report.__dict__, ensure_ascii=False))
    finally:
        probe.close()


if __name__ == "__main__":
    main()
