import asyncio
import json
from typing import Protocol

import asyncpg

from agent_engine.config import Settings


class AuditRepository(Protocol):
    """工具调用审计写入协议。"""

    async def start(self, trace_id: str, thread_id: str | None, tool_call_id: str, tool_name: str, payload: dict) -> None:
        """在工具执行前写入 STARTED。"""
        ...

    async def finish(self, tool_call_id: str, status: str, latency_ms: int, response: dict | None, error: str | None) -> None:
        """在工具执行后更新终态、响应和耗时。"""
        ...

    async def blocked(self, trace_id: str, thread_id: str | None, tool_call_id: str, tool_name: str, payload: dict, error: str) -> None:
        """在工具未执行时直接写入 BLOCKED。"""
        ...


class PostgresAuditRepository:
    """使用 audit_tool_calls 表记录工具调用前后状态。"""

    def __init__(self, settings: Settings):
        """保存数据库配置，连接池延迟到首次审计时创建。"""
        self._dsn = settings.postgres_dsn
        self._pool: asyncpg.Pool | None = None
        self._pool_lock = asyncio.Lock()

    async def close(self) -> None:
        """关闭审计连接池。"""
        if self._pool is not None:
            await self._pool.close()
            self._pool = None

    async def start(self, trace_id, thread_id, tool_call_id, tool_name, payload) -> None:
        """插入 STARTED 审计行。"""
        await self._execute(
            """
            INSERT INTO audit_tool_calls (
                trace_id, thread_id, tool_call_id, tool_name, request_payload, status
            ) VALUES ($1, $2, $3, $4, CAST($5 AS jsonb), 'STARTED')
            """,
            trace_id, thread_id, tool_call_id, tool_name, self._json(payload),
        )

    async def finish(self, tool_call_id, status, latency_ms, response, error) -> None:
        """更新单次工具尝试的最终状态和耗时。"""
        await self._execute(
            """
            UPDATE audit_tool_calls
            SET status = $1, response_payload = CAST($2 AS jsonb),
                error_message = $3, latency_ms = $4
            WHERE tool_call_id = $5
            """,
            status,
            self._json(response) if response is not None else None,
            error,
            latency_ms,
            tool_call_id,
        )

    async def blocked(self, trace_id, thread_id, tool_call_id, tool_name, payload, error) -> None:
        """插入 BLOCKED 审计行，不执行底层工具。"""
        await self._execute(
            """
            INSERT INTO audit_tool_calls (
                trace_id, thread_id, tool_call_id, tool_name,
                request_payload, status, error_message, latency_ms
            ) VALUES ($1, $2, $3, $4, CAST($5 AS jsonb), 'BLOCKED', $6, 0)
            """,
            trace_id, thread_id, tool_call_id, tool_name, self._json(payload), error,
        )

    async def _execute(self, query: str, *args) -> None:
        """在连接池内执行审计写入。"""
        pool = await self._get_pool()
        async with pool.acquire() as connection:
            await connection.execute(query, *args)

    async def _get_pool(self) -> asyncpg.Pool:
        """按需创建小型审计连接池，避免并发重复初始化。"""
        if self._pool is None:
            async with self._pool_lock:
                if self._pool is None:
                    self._pool = await asyncpg.create_pool(dsn=self._dsn, min_size=1, max_size=2)
        return self._pool

    @staticmethod
    def _json(payload: dict) -> str:
        """将请求或响应安全序列化为 JSON 文本。"""
        return json.dumps(payload, ensure_ascii=False, default=str)
