from dataclasses import replace
from agent_engine.rag.embeddings import EmbeddingClient
from agent_engine.rag.errors import EmbeddingUnavailableError
from agent_engine.rag.models import PolicyChunk
from agent_engine.rag.repository import PolicyRepository
from agent_engine.rag.schemas import RetrievalResponse, RetrievedChunk

_POLICY_TERMS = ("退款", "退货", "七天", "无理由", "签收", "大额", "高风险", "人工", "复核", "refund", "return")
_KEYWORDS = ("七天", "无理由", "退款", "退货", "签收", "大额", "高风险", "人工", "复核")


class PolicyRetrievalService:
    """组合 pgvector 相似度与确定性中文关键词兜底的政策检索服务。"""

    def __init__(
        self,
        repository: PolicyRepository,
        embedding_client: EmbeddingClient | None = None,
        vector_threshold: float = 0.65,
        default_top_k: int = 3,
    ):
        """注入仓库、可选 embedding 客户端和检索阈值。"""
        self._repository = repository
        self._embedding_client = embedding_client
        self._vector_threshold = vector_threshold
        self._default_top_k = default_top_k

    async def retrieve(self, query: str, top_k: int | None = None) -> RetrievalResponse:
        """执行向量优先、关键词兜底的只读政策检索。"""
        limit = top_k or self._default_top_k
        if not any(term in query.lower() for term in _POLICY_TERMS):
            return self._review("NO_POLICY_MATCH")

        if self._embedding_client is not None:
            try:
                vector = await self._embedding_client.embed(query)
                candidates = await self._repository.vector_search(vector, limit)
            except EmbeddingUnavailableError:
                # 仅 embedding 网络故障允许降级；维度错误必须直接暴露。
                candidates = []
            if candidates:
                best = max(candidates, key=lambda chunk: chunk.score)
                if best.score >= self._vector_threshold:
                    return self._ok("VECTOR", best.score, [self._chunk(best)])

        keywords = [keyword for keyword in _KEYWORDS if keyword in query]
        candidates = await self._repository.keyword_search("REFUND-DEMO", keywords, limit)
        if candidates:
            best, score = self._best_keyword(candidates, keywords)
            if score >= 0.5:
                return self._ok("KEYWORD_FALLBACK", score, [self._chunk(replace(best, score=score))])
        return self._review("LOW_CONFIDENCE")

    @staticmethod
    def _best_keyword(candidates: list[PolicyChunk], keywords: list[str]) -> tuple[PolicyChunk, float]:
        """按命中关键词数量和标题命中计算确定性兜底分数。"""
        best = candidates[0]
        best_score = -1.0
        for chunk in candidates:
            matched = [keyword for keyword in keywords if keyword in chunk.title or keyword in chunk.content]
            title_hit = any(keyword in chunk.title for keyword in keywords)
            score = min(0.4 + 0.15 * len(matched) + (0.2 if title_hit else 0.0), 0.99)
            if score > best_score:
                best, best_score = chunk, score
        return best, best_score

    @staticmethod
    def _chunk(chunk: PolicyChunk) -> RetrievedChunk:
        """将仓库政策片段映射为 API 响应片段。"""
        return RetrievedChunk(
            id=chunk.id,
            policyCode=chunk.policy_code,
            policyVersion=chunk.policy_version,
            title=chunk.title,
            content=chunk.content,
            score=chunk.score,
        )

    @staticmethod
    def _ok(source: str, confidence: float, chunks: list[RetrievedChunk]) -> RetrievalResponse:
        """构造达到阈值的检索成功响应。"""
        return RetrievalResponse(
            status="OK",
            source=source,
            confidence=round(confidence, 6),
            policyCode="REFUND-DEMO",
            reasonCode="OK",
            chunks=chunks,
        )

    @staticmethod
    def _review(reason_code: str) -> RetrievalResponse:
        """无可靠结果时返回人工复核，不给出政策片段。"""
        return RetrievalResponse(
            status="REVIEW_REQUIRED",
            source="NONE",
            confidence=0.0,
            policyCode=None,
            reasonCode=reason_code,
            chunks=[],
        )
