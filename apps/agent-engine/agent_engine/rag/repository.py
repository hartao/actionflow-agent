import asyncio
from typing import Protocol

import asyncpg

from agent_engine.config import Settings
from agent_engine.rag.embeddings import vector_literal
from agent_engine.rag.errors import RetrievalUnavailableError
from agent_engine.rag.models import PolicyChunk


class PolicyRepository(Protocol):
    """政策向量与关键词检索的数据访问协议。"""

    async def vector_search(self, vector: list[float], limit: int) -> list[PolicyChunk]:
        """按余弦距离查询相似政策片段。"""
        ...

    async def keyword_search(self, policy_code: str, keywords: list[str], limit: int) -> list[PolicyChunk]:
        """按政策编码和确定性中文关键词查询片段。"""
        ...

    async def list_without_embedding(self, limit: int) -> list[PolicyChunk]:
        """查询尚待生成向量的政策片段。"""
        ...

    async def update_embedding(self, chunk_id: int, vector: list[float]) -> None:
        """更新指定片段的向量。"""
        ...


class PostgresPolicyRepository:
    """使用 asyncpg 连接 PostgreSQL/pgvector 的政策仓库。"""

    def __init__(self, settings: Settings):
        """保存数据库配置，连接池延迟到首次查询时创建。"""
        self._dsn = settings.postgres_dsn
        self._pool: asyncpg.Pool | None = None
        self._pool_lock = asyncio.Lock()

    async def close(self) -> None:
        """关闭 PostgreSQL 连接池。"""
        if self._pool is not None:
            await self._pool.close()
            self._pool = None

    async def vector_search(self, vector: list[float], limit: int) -> list[PolicyChunk]:
        """使用 <=> 余弦距离排序并返回相似度分数。"""
        rows = await self._fetch(
            """
            SELECT id, policy_code, policy_version, title, content,
                   1 - (embedding <=> $1::vector) AS score
            FROM policy_chunks
            WHERE embedding IS NOT NULL
              AND effective_from <= now()
              AND (effective_to IS NULL OR effective_to > now())
            ORDER BY embedding <=> $1::vector
            LIMIT $2
            """,
            vector_literal(vector),
            limit,
        )
        return [self._to_chunk(row) for row in rows]

    async def keyword_search(self, policy_code: str, keywords: list[str], limit: int) -> list[PolicyChunk]:
        """使用参数化 ILIKE 匹配中文关键词，避免依赖 simple 分词。"""
        if not keywords:
            return []
        rows = await self._fetch(
            """
            SELECT id, policy_code, policy_version, title, content, 0.0 AS score
            FROM policy_chunks
            WHERE policy_code = $1
              AND effective_from <= now()
              AND (effective_to IS NULL OR effective_to > now())
              AND (title || ' ' || content) ILIKE ANY (
                  SELECT '%' || keyword || '%' FROM unnest($2::text[]) AS keyword
              )
            ORDER BY effective_from DESC, id DESC
            LIMIT $3
            """,
            policy_code,
            keywords,
            limit,
        )
        return [self._to_chunk(row) for row in rows]

    async def list_without_embedding(self, limit: int) -> list[PolicyChunk]:
        """查询需要补充向量的政策片段。"""
        rows = await self._fetch(
            """
            SELECT id, policy_code, policy_version, title, content, 0.0 AS score
            FROM policy_chunks
            WHERE embedding IS NULL
            ORDER BY id
            LIMIT $1
            """,
            limit,
        )
        return [self._to_chunk(row) for row in rows]

    async def update_embedding(self, chunk_id: int, vector: list[float]) -> None:
        """以 pgvector 类型更新单个政策片段。"""
        await self._fetch(
            "UPDATE policy_chunks SET embedding = $1::vector, updated_at = now() WHERE id = $2",
            vector_literal(vector),
            chunk_id,
        )

    async def _fetch(self, query: str, *args) -> list[asyncpg.Record]:
        """在连接池内执行查询并统一转换数据库异常。"""
        try:
            pool = await self._get_pool()
            async with pool.acquire() as connection:
                return await connection.fetch(query, *args)
        except (asyncpg.PostgresError, OSError) as exception:
            raise RetrievalUnavailableError("PostgreSQL policy retrieval failed") from exception

    async def _get_pool(self) -> asyncpg.Pool:
        """按需创建有界连接池，避免每个请求新建连接。"""
        if self._pool is None:
            async with self._pool_lock:
                # 双重检查，避免并发首次查询重复创建连接池。
                if self._pool is None:
                    self._pool = await asyncpg.create_pool(dsn=self._dsn, min_size=1, max_size=5)
        return self._pool

    @staticmethod
    def _to_chunk(row: asyncpg.Record) -> PolicyChunk:
        """将数据库记录映射为政策片段对象。"""
        return PolicyChunk(
            id=row["id"],
            policy_code=row["policy_code"],
            policy_version=row["policy_version"],
            title=row["title"],
            content=row["content"],
            score=float(row["score"] or 0.0),
        )
