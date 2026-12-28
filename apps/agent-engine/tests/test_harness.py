import asyncio

import pytest
from pydantic import BaseModel

from harness.core import AgentHarness
from harness.models import HarnessLimits, ToolSpec


class OrderInput(BaseModel):
    """订单工具输入。"""

    order_no: str


class TemporaryError(Exception):
    """模拟可重试的瞬时故障。"""


class MemoryAudit:
    """以内存列表记录审计调用。"""

    def __init__(self):
        """初始化审计记录列表。"""
        self.records = []

    async def start(self, trace_id, thread_id, tool_call_id, tool_name, payload):
        """记录 STARTED。"""
        self.records.append({"status": "STARTED", "id": tool_call_id, "payload": payload})

    async def finish(self, tool_call_id, status, latency_ms, response, error):
        """记录终态和耗时。"""
        self.records.append({"status": status, "id": tool_call_id, "latency_ms": latency_ms, "error": error})

    async def blocked(self, trace_id, thread_id, tool_call_id, tool_name, payload, error):
        """记录 BLOCKED。"""
        self.records.append({"status": "BLOCKED", "id": tool_call_id, "error": error})


class Handler:
    """可配置延迟、失败次数和返回值的异步工具。"""

    def __init__(self, result=None, failures=0, delay=0):
        """初始化处理器行为。"""
        self.result = result or {"status": "UP"}
        self.failures = failures
        self.delay = delay
        self.calls = 0

    async def __call__(self, validated):
        """按配置失败、等待或返回结果。"""
        self.calls += 1
        if self.failures >= self.calls:
            raise TemporaryError("temporary")
        if self.delay:
            await asyncio.sleep(self.delay)
        return self.result


def harness(handler, **limits):
    """使用单个订单工具和内存审计创建 Harness。"""
    kwargs = {"idempotent": True, "transient_errors": (TemporaryError,)}
    kwargs.update({key: value for key, value in limits.items() if key in ("idempotent", "transient_errors")})
    limit_args = {key: value for key, value in limits.items() if key not in kwargs}
    audit = MemoryAudit()
    spec = ToolSpec("order", OrderInput, handler, **kwargs)
    return AgentHarness([spec], audit, HarnessLimits(**limit_args)), audit


async def test_success_writes_started_and_succeeded_audit():
    """成功调用先写 STARTED，再写 SUCCEEDED。"""
    handler = Handler()
    agent, audit = harness(handler)
    result = await agent.execute("order", {"order_no": "A-1"}, thread_id="thread-1")
    assert result.status == "SUCCEEDED"
    assert result.attempts == 1
    assert [record["status"] for record in audit.records] == ["STARTED", "SUCCEEDED"]
    assert audit.records[0]["id"] == audit.records[1]["id"]
    assert result.latency_ms >= 0


async def test_unknown_tool_is_blocked_without_handler():
    """非白名单工具直接 BLOCKED。"""
    agent, audit = harness(Handler())
    result = await agent.execute("refund", {})
    assert result.status == "BLOCKED"
    assert result.error_code == "TOOL_NOT_ALLOWED"
    assert audit.records[0]["status"] == "BLOCKED"


async def test_extra_model_fields_are_blocked():
    """模型额外注入金额等未声明字段时拒绝执行。"""
    handler = Handler()
    agent, audit = harness(handler)
    result = await agent.execute("order", {"order_no": "A-1", "amount": 0.01})
    assert result.status == "BLOCKED"
    assert result.error_code == "VALIDATION_FAILED"
    assert handler.calls == 0


async def test_idempotent_transient_failure_retries_once():
    """幂等瞬时故障在限制内重试一次并记录两次尝试。"""
    handler = Handler(failures=1)
    agent, audit = harness(handler, max_retries=1)
    result = await agent.execute("order", {"order_no": "A-1"})
    assert result.status == "SUCCEEDED"
    assert result.attempts == 2
    assert handler.calls == 2
    assert [record["status"] for record in audit.records] == ["STARTED", "FAILED", "STARTED", "SUCCEEDED"]


async def test_non_idempotent_failure_is_not_retried():
    """非幂等工具即使发生瞬时故障也不重试。"""
    handler = Handler(failures=1)
    agent, _ = harness(handler, idempotent=False, max_retries=3)
    result = await agent.execute("order", {"order_no": "A-1"})
    assert result.status == "FAILED"
    assert handler.calls == 1


async def test_per_call_timeout_is_enforced():
    """单次调用超时硬截断并返回失败。"""
    handler = Handler(delay=0.05)
    agent, _ = harness(handler, per_call_timeout=0.001, max_retries=0)
    result = await agent.execute("order", {"order_no": "A-1"})
    assert result.status == "FAILED"
    assert result.error_code == "PER_CALL_TIMEOUT"


async def test_total_timeout_blocks_later_calls():
    """总时限到期后不再执行新工具。"""
    import time

    handler = Handler()
    agent, _ = harness(handler)
    agent._deadline = time.monotonic() - 1
    result = await agent.execute("order", {"order_no": "A-1"})
    assert result.status == "BLOCKED"
    assert result.error_code == "TOTAL_TIMEOUT_EXCEEDED"
    assert handler.calls == 0


async def test_max_steps_blocks_next_logical_call():
    """超过最大步数后返回 BLOCKED。"""
    agent, _ = harness(Handler(), max_steps=1)
    first = await agent.execute("order", {"order_no": "A-1"})
    second = await agent.execute("order", {"order_no": "A-1"})
    assert first.status == "SUCCEEDED"
    assert second.status == "BLOCKED"
    assert second.error_code == "MAX_STEPS_EXCEEDED"


async def test_consecutive_failures_block_later_calls():
    """连续失败达到阈值后阻止后续执行。"""
    agent, _ = harness(Handler(failures=2), consecutive_failure_limit=1, max_retries=0)
    first = await agent.execute("order", {"order_no": "A-1"})
    second = await agent.execute("order", {"order_no": "A-1"})
    assert first.status == "FAILED"
    assert second.status == "BLOCKED"
    assert second.error_code == "CONSECUTIVE_FAILURES"


def test_invalid_limits_are_rejected():
    """非法护栏配置在初始化时直接失败。"""
    with pytest.raises(ValueError):
        HarnessLimits(max_steps=0)
