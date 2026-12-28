import json

import httpx

from agent_engine.config import Settings
from agent_engine.rag.schemas import RetrievedChunk


class PolicyAnswerClient:
    """只根据已检索政策片段生成只读解释，不注册任何工具。"""

    def __init__(self, settings: Settings, transport: httpx.AsyncBaseTransport | None = None):
        """初始化聊天模型配置和共享异步客户端。"""
        self._model = settings.openai_chat_model
        self._client = httpx.AsyncClient(
            base_url=settings.openai_base_url.rstrip("/"),
            headers={"Authorization": f"Bearer {settings.openai_api_key.get_secret_value()}"},
            timeout=settings.openai_timeout_seconds,
            transport=transport,
        )

    async def close(self) -> None:
        """关闭聊天模型连接池。"""
        await self._client.aclose()

    async def answer(self, query: str, chunks: list[RetrievedChunk]) -> str:
        """仅使用政策片段回答，不允许执行退款或其他写操作。"""
        messages = [
            {
                "role": "system",
                "content": (
                    "你是只读政策解释器。只能引用给定政策片段回答，不能编造金额、资格或新规则，"
                    "不能调用工具、批准或执行退款。片段不足时明确要求人工复核。"
                ),
            },
            {
                "role": "user",
                "content": json.dumps(
                    {"question": query, "policy_chunks": [chunk.model_dump() for chunk in chunks]},
                    ensure_ascii=False,
                ),
            },
        ]
        response = await self._client.post(
            "/chat/completions",
            json={"model": self._model, "messages": messages, "temperature": 0, "max_tokens": 512},
        )
        response.raise_for_status()
        content = response.json()["choices"][0]["message"]["content"]
        return content.strip() if isinstance(content, str) else "检索完成，请根据政策片段进行人工复核。"
