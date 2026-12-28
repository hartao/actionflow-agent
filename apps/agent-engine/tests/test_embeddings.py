import httpx
import pytest

from agent_engine.config import Settings
from agent_engine.rag.embeddings import EmbeddingClient, vector_literal
from agent_engine.rag.errors import EmbeddingDimensionError


def settings(dimension: int) -> Settings:
    """返回指定预期维度的测试配置。"""
    return Settings(
        openai_base_url="http://llm.test",
        openai_api_key="test-key",
        openai_embedding_model="test-model",
        openai_embedding_dimension=dimension,
    )


async def test_embedding_dimension_is_validated():
    """实际维度与配置一致时返回向量。"""
    transport = httpx.MockTransport(
        lambda request: httpx.Response(200, json={"data": [{"embedding": [0.1, 0.2, 0.3]}]})
    )
    client = EmbeddingClient(settings(3), transport=transport)
    try:
        assert await client.embed("test") == [0.1, 0.2, 0.3]
    finally:
        await client.close()


async def test_embedding_dimension_mismatch_fails_clearly():
    """实际维度与表结构不一致时抛出明确异常。"""
    transport = httpx.MockTransport(
        lambda request: httpx.Response(200, json={"data": [{"embedding": [0.1, 0.2, 0.3]}]})
    )
    client = EmbeddingClient(settings(1024), transport=transport)
    try:
        with pytest.raises(EmbeddingDimensionError) as error:
            await client.embed("test")
        assert error.value.expected == 1024
        assert error.value.actual == 3
    finally:
        await client.close()


def test_vector_literal_uses_pgvector_format():
    """向量文本使用 pgvector 方括号格式。"""
    assert vector_literal([0.1, 0.2]) == "[0.1,0.2]"
