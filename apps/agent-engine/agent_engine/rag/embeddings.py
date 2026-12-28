import httpx

from agent_engine.config import Settings
from agent_engine.rag.errors import EmbeddingDimensionError, EmbeddingUnavailableError


class EmbeddingClient:
    """调用 OpenAI 兼容 embeddings，并校验实测维度。"""

    def __init__(self, settings: Settings, transport: httpx.AsyncBaseTransport | None = None):
        """初始化模型、维度配置和共享异步客户端。"""
        self._model = settings.openai_embedding_model
        self._expected_dimension = settings.openai_embedding_dimension
        self._client = httpx.AsyncClient(
            base_url=settings.openai_base_url.rstrip("/"),
            headers={"Authorization": f"Bearer {settings.openai_api_key.get_secret_value()}"},
            timeout=settings.openai_timeout_seconds,
            transport=transport,
        )

    async def close(self) -> None:
        """关闭 embedding 连接池。"""
        await self._client.aclose()

    async def embed(self, text: str) -> list[float]:
        """生成单个文本向量，并在写入前验证维度。"""
        try:
            response = await self._client.post(
                "/embeddings",
                json={"model": self._model, "input": text},
            )
        except httpx.HTTPError as exception:
            raise EmbeddingUnavailableError("Embedding request failed") from exception
        if response.is_error:
            raise EmbeddingUnavailableError(f"Embedding returned HTTP {response.status_code}")
        try:
            vector = response.json()["data"][0]["embedding"]
        except (ValueError, KeyError, IndexError) as exception:
            raise EmbeddingUnavailableError("Embedding response is invalid") from exception
        if len(vector) != self._expected_dimension:
            raise EmbeddingDimensionError(self._expected_dimension, len(vector))
        return vector


def vector_literal(vector: list[float]) -> str:
    """将 Python 浮点列表转换为 pgvector 文本格式。"""
    return "[" + ",".join(format(value, ".12g") for value in vector) + "]"
