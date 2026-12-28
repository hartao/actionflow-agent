from dataclasses import dataclass
from typing import Any, Awaitable, Callable, Literal

from pydantic import BaseModel


@dataclass(frozen=True)
class ToolSpec:
    """工具白名单配置、输入模型、异步处理器和重试边界。"""

    name: str
    input_model: type[BaseModel]
    handler: Callable[[BaseModel], Awaitable[Any]]
    idempotent: bool = False
    transient_errors: tuple[type[Exception], ...] = ()


@dataclass(frozen=True)
class HarnessLimits:
    """步数、单次/总超时、重试和连续失败上限。"""

    max_steps: int = 8
    per_call_timeout: float = 2.0
    total_timeout: float = 8.0
    max_retries: int = 1
    consecutive_failure_limit: int = 2

    def __post_init__(self) -> None:
        """拒绝零或负数的护栏配置，避免无限执行。"""
        if self.max_steps <= 0 or self.consecutive_failure_limit <= 0:
            raise ValueError("max_steps and consecutive_failure_limit must be positive")
        if self.per_call_timeout <= 0 or self.total_timeout <= 0:
            raise ValueError("timeouts must be positive")
        if self.max_retries < 0:
            raise ValueError("max_retries must be non-negative")


@dataclass(frozen=True)
class ToolResult:
    """工具执行结果、审计标识、状态和尝试次数。"""

    trace_id: str
    tool_call_id: str | None
    status: Literal["SUCCEEDED", "FAILED", "BLOCKED"]
    value: Any = None
    error_code: str | None = None
    attempts: int = 0
    latency_ms: int = 0
