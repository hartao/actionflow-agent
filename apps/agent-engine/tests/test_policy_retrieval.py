import pytest
from fastapi.testclient import TestClient

from agent_engine.main import app, get_policy_retrieval_service
from agent_engine.rag.errors import EmbeddingDimensionError, EmbeddingUnavailableError
from agent_engine.rag.models import PolicyChunk
from agent_engine.rag.schemas import RetrievalResponse
from agent_engine.rag.service import PolicyRetrievalService


class FakeRepository:
    """提供可控的向量和关键词候选结果。"""

    def __init__(self, vector_results=None, keyword_results=None):
        """初始化候选结果和调用记录。"""
        self.vector_results = vector_results or []
        self.keyword_results = keyword_results or []
        self.keyword_calls = []

    async def vector_search(self, vector, limit):
        """返回预设向量候选。"""
        return self.vector_results

    async def keyword_search(self, policy_code, keywords, limit):
        """记录关键词调用并返回预设候选。"""
        self.keyword_calls.append((policy_code, keywords, limit))
        return self.keyword_results


class FakeEmbedding:
    """提供固定向量或模拟 embedding 故障。"""

    def __init__(self, error=None):
        """初始化可选异常。"""
        self.error = error

    async def embed(self, text):
        """返回固定向量或抛出预设异常。"""
        if self.error:
            raise self.error
        return [0.1] * 1024


def chunk(score=0.0):
    """创建演示政策片段。"""
    return PolicyChunk(
        id=1,
        policy_code="REFUND-DEMO",
        policy_version="1.0",
        title="七天无理由退货",
        content="签收后七天内可以申请七天无理由退货。",
        score=score,
    )


async def test_vector_result_above_threshold_is_used():
    """向量达到阈值时不调用关键词兜底。"""
    repository = FakeRepository(vector_results=[chunk(0.9)])
    service = PolicyRetrievalService(repository, FakeEmbedding(), vector_threshold=0.65)
    response = await service.retrieve("签收后七天可以退货吗")
    assert response.status == "OK"
    assert response.source == "VECTOR"
    assert response.confidence == 0.9
    assert repository.keyword_calls == []


async def test_low_vector_score_falls_back_to_keyword():
    """向量低分时使用确定性中文关键词兜底。"""
    repository = FakeRepository(vector_results=[chunk(0.2)], keyword_results=[chunk()])
    service = PolicyRetrievalService(repository, FakeEmbedding(), vector_threshold=0.65)
    response = await service.retrieve("七天无理由退货")
    assert response.status == "OK"
    assert response.source == "KEYWORD_FALLBACK"
    assert response.confidence == 0.99
    assert response.chunks[0].score == 0.99


async def test_embedding_failure_can_use_keyword_fallback():
    """仅 embedding 网络故障允许进入关键词兜底。"""
    repository = FakeRepository(keyword_results=[chunk()])
    service = PolicyRetrievalService(
        repository,
        FakeEmbedding(EmbeddingUnavailableError("timeout")),
    )
    response = await service.retrieve("七天无理由退货")
    assert response.status == "OK"
    assert response.source == "KEYWORD_FALLBACK"


async def test_no_policy_match_requires_review():
    """非政策问题不调用仓库，直接转人工。"""
    repository = FakeRepository()
    service = PolicyRetrievalService(repository, FakeEmbedding())
    response = await service.retrieve("今天天气如何")
    assert response.status == "REVIEW_REQUIRED"
    assert response.reason_code == "NO_POLICY_MATCH"
    assert repository.keyword_calls == []


async def test_no_retrieval_result_requires_review():
    """向量与关键词都无可靠结果时转人工。"""
    repository = FakeRepository()
    service = PolicyRetrievalService(repository, FakeEmbedding())
    response = await service.retrieve("退款政策是什么")
    assert response.status == "REVIEW_REQUIRED"
    assert response.reason_code == "LOW_CONFIDENCE"
    assert response.chunks == []


async def test_dimension_error_is_not_hidden_by_fallback():
    """维度配置错误必须直接抛出，不能伪装成低置信度。"""
    repository = FakeRepository(keyword_results=[chunk()])
    service = PolicyRetrievalService(
        repository,
        FakeEmbedding(EmbeddingDimensionError(1024, 1536)),
    )
    with pytest.raises(EmbeddingDimensionError):
        await service.retrieve("七天无理由退货")
    assert repository.keyword_calls == []


def test_retrieval_endpoint_passes_query_and_top_k():
    """检索 API 正确传递查询文本和 topK。"""
    class FakeService:
        """记录 API 入参并返回固定检索响应。"""

        def __init__(self):
            """初始化 API 入参记录。"""
            self.args = None

        async def retrieve(self, query, top_k=None):
            """记录查询参数并返回空结果。"""
            self.args = (query, top_k)
            return RetrievalResponse(
                status="REVIEW_REQUIRED",
                source="NONE",
                confidence=0.0,
                reasonCode="LOW_CONFIDENCE",
                chunks=[],
            )

    fake = FakeService()
    app.dependency_overrides[get_policy_retrieval_service] = lambda: fake
    with TestClient(app) as client:
        response = client.post("/api/retrieval/query", json={"query": "退款政策", "topK": 2})
    app.dependency_overrides.clear()
    assert response.status_code == 200
    assert response.json()["status"] == "REVIEW_REQUIRED"
    assert fake.args == ("退款政策", 2)
