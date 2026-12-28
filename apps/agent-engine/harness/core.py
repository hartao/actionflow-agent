import asyncio
import time
from uuid import uuid4

from pydantic import ValidationError

from harness.audit import AuditRepository
from harness.models import HarnessLimits, ToolResult, ToolSpec


class AgentHarness:
    """执行白名单工具，并提供步数、超时、校验、重试和审计护栏。"""

    def __init__(self, tools: list[ToolSpec], audit: AuditRepository, limits: HarnessLimits | None = None):
        """初始化工具注册表、审计和单次运行状态。"""
        self._tools = {tool.name: tool for tool in tools}
        self._audit = audit
        self._limits = limits or HarnessLimits()
        self._trace_id = str(uuid4())
        self._thread_id = None
        self._deadline = None
        self._steps = 0
        self._consecutive_failures = 0

    @property
    def trace_id(self) -> str:
        """返回本次 Harness 运行的统一追踪标识。"""
        return self._trace_id

    async def execute(self, name: str, payload: dict, thread_id: str | None = None) -> ToolResult:
        """执行一次逻辑工具调用，并返回成功、失败或拦截结果。"""
        if self._deadline is None:
            self._deadline = time.monotonic() + self._limits.total_timeout
        self._thread_id = thread_id or self._thread_id
        if self._steps >= self._limits.max_steps:
            return await self._blocked(name, payload, "MAX_STEPS_EXCEEDED")
        if self._consecutive_failures >= self._limits.consecutive_failure_limit:
            return await self._blocked(name, payload, "CONSECUTIVE_FAILURES")
        if time.monotonic() >= self._deadline:
            return await self._blocked(name, payload, "TOTAL_TIMEOUT_EXCEEDED")

        spec = self._tools.get(name)
        if spec is None:
            return await self._blocked(name, payload, "TOOL_NOT_ALLOWED")
        try:
            if not isinstance(payload, dict):
                return await self._blocked(name, payload, "VALIDATION_FAILED")
            accepted_fields = {
                field.alias or field_name
                for field_name, field in spec.input_model.model_fields.items()
            }
            # Pydantic 默认可能忽略额外字段，Harness 必须显式拒绝模型注入字段。
            if set(payload) - accepted_fields:
                return await self._blocked(name, payload, "VALIDATION_FAILED")
            validated = spec.input_model.model_validate(payload)
        except ValidationError:
            return await self._blocked(name, payload, "VALIDATION_FAILED")

        self._steps += 1
        attempts = 0
        while attempts <= self._limits.max_retries:
            attempts += 1
            tool_call_id = str(uuid4())
            started = time.monotonic()
            await self._audit.start(self._trace_id, self._thread_id, tool_call_id, name, validated.model_dump(mode="json"))
            remaining = self._deadline - time.monotonic()
            if remaining <= 0:
                return await self._finish_failure(tool_call_id, started, attempts, "TOTAL_TIMEOUT_EXCEEDED")
            try:
                value = await asyncio.wait_for(
                    spec.handler(validated),
                    timeout=min(self._limits.per_call_timeout, remaining),
                )
            except asyncio.TimeoutError:
                retry = self._can_retry(spec, asyncio.TimeoutError(), attempts)
                result = await self._finish_failure(tool_call_id, started, attempts, "PER_CALL_TIMEOUT")
            except spec.transient_errors as exception:
                retry = self._can_retry(spec, exception, attempts)
                result = await self._finish_failure(tool_call_id, started, attempts, type(exception).__name__)
            except Exception as exception:
                retry = False
                result = await self._finish_failure(tool_call_id, started, attempts, type(exception).__name__)
            else:
                latency = self._latency(started)
                await self._audit.finish(tool_call_id, "SUCCEEDED", latency, self._json_value(value), None)
                self._consecutive_failures = 0
                return ToolResult(self._trace_id, tool_call_id, "SUCCEEDED", value, attempts=attempts, latency_ms=latency)

            if not retry:
                return result

        return result

    def _can_retry(self, spec: ToolSpec, exception: Exception, attempts: int) -> bool:
        """仅允许幂等工具的瞬时故障在步数、重试和总时限内重试。"""
        return (
            spec.idempotent
            and isinstance(exception, spec.transient_errors)
            and attempts <= self._limits.max_retries
            and self._steps < self._limits.max_steps
            and time.monotonic() < self._deadline
        )

    async def _finish_failure(self, tool_call_id: str, started: float, attempts: int, error: str) -> ToolResult:
        """更新失败审计并累计连续失败次数。"""
        latency = self._latency(started)
        await self._audit.finish(tool_call_id, "FAILED", latency, None, error)
        self._consecutive_failures += 1
        return ToolResult(self._trace_id, tool_call_id, "FAILED", error_code=error, attempts=attempts, latency_ms=latency)

    async def _blocked(self, name: str, payload: dict, error: str) -> ToolResult:
        """不执行底层工具，直接记录 BLOCKED 审计。"""
        tool_call_id = str(uuid4())
        await self._audit.blocked(self._trace_id, self._thread_id, tool_call_id, name, payload, error)
        return ToolResult(self._trace_id, tool_call_id, "BLOCKED", error_code=error)

    @staticmethod
    def _latency(started: float) -> int:
        """计算单次尝试毫秒耗时，允许快速调用为 0。"""
        return max(0, round((time.monotonic() - started) * 1000))

    @staticmethod
    def _json_value(value):
        """将常见工具响应转换为可序列化结构。"""
        if hasattr(value, "model_dump"):
            return value.model_dump(mode="json")
        if isinstance(value, (dict, list, str, int, float, bool)) or value is None:
            return value
        return {"result": str(value)}
