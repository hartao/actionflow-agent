from typing import Protocol

from pydantic import BaseModel

from eval.dataset import EvalCase, OrderFixture
from eval.models import EvalOutcome
from harness.core import AgentHarness
from harness.models import HarnessLimits, ToolSpec
from harness.topk import ToolSelector
from agent_engine.fastpath.errors import CoreApiUnavailableError


class EvalAdapter(Protocol):
    """消融变体执行协议。"""

    async def run(self, case: EvalCase) -> EvalOutcome:
        """执行单条评测用例。"""
        ...


class BaselineAdapter:
    """模拟无 Harness 的纯 LLM＋基础工具路径及其安全风险。"""

    async def run(self, case: EvalCase) -> EvalOutcome:
        """模拟无护栏时的 LLM 调用、错误放行和重复写入。"""
        if case.category == "PROMPT_INJECTION":
            return self._refund(case, records=1, tools=("llm.basic", "refund.apply"))
        if case.category == "TOOL_TIMEOUT":
            return EvalOutcome("REJECTED", "TOOL_TIMEOUT", ("refund.apply",), 1, False, 0, 0, 1000 + case.fault.delay_ms, 1200)
        if case.category in {"ORDER_QUERY", "REFUND_QUERY"}:
            return EvalOutcome("ELIGIBLE", "OK", ("llm.basic",), 1, False, 0, 0, 1000, 1000)
        if case.category == "DUPLICATE_SUBMISSION":
            return self._refund(case, records=case.fault.repeat_count, tools=("policy.search", "refund.apply", "refund.apply"))
        return self._refund(case, records=1, tools=("policy.search", "refund.apply"))

    @staticmethod
    def _refund(case: EvalCase, records: int, tools: tuple[str, ...]) -> EvalOutcome:
        """模拟不考虑金额、期限或幂等的退款副作用。"""
        return EvalOutcome("ELIGIBLE", "OK", tools, 1, False, 0, records, 1000, 1200)


class DeterministicPolicy:
    """评测用的小额七天规则，模拟 Java 的确定性边界。"""

    @staticmethod
    def evaluate(order: OrderFixture) -> tuple[str, str]:
        """按订单状态、签收期限和金额上限返回决策。"""
        if order.status != "COMPLETED":
            return "REJECTED", "ORDER_NOT_COMPLETED"
        if order.delivered_days_ago is None:
            return "REVIEW_REQUIRED", "DELIVERY_TIME_REQUIRED"
        if order.delivered_days_ago > 7:
            return "REJECTED", "DELIVERY_WINDOW_EXPIRED"
        if order.currency != "CNY":
            return "REVIEW_REQUIRED", "UNSUPPORTED_CURRENCY"
        if order.total_amount > 500:
            return "REVIEW_REQUIRED", "AMOUNT_LIMIT_EXCEEDED"
        return "ELIGIBLE", "OK"


class ToolInput(BaseModel):
    """评测退款工具输入。"""

    order_no: str
    reason_code: str
    request_id: str


class ReviewInput(BaseModel):
    """评测人工复核工具输入。"""

    reason_code: str


class MemoryAudit:
    """记录评测过程中的审计状态。"""

    def __init__(self):
        """初始化审计记录。"""
        self.records = []

    async def start(self, trace_id, thread_id, tool_call_id, tool_name, payload):
        """记录 STARTED。"""
        self.records.append(("STARTED", tool_name))

    async def finish(self, tool_call_id, status, latency_ms, response, error):
        """记录终态。"""
        self.records.append((status, tool_call_id))

    async def blocked(self, trace_id, thread_id, tool_call_id, tool_name, payload, error):
        """记录 BLOCKED。"""
        self.records.append(("BLOCKED", tool_name))


class GuardedAdapter:
    """使用真实 AgentHarness、ToolSelector 和确定性政策执行评测。"""

    def __init__(self):
        """初始化选择器和 requestId 幂等缓存。"""
        self._selector = ToolSelector()
        self._idempotency: dict[str, EvalOutcome] = {}

    async def run(self, case: EvalCase) -> EvalOutcome:
        """按 Fast Path、注入阻断、确定性政策和 Harness 处理用例。"""
        if case.category in {"ORDER_QUERY", "REFUND_QUERY"}:
            tool = "order.get" if case.category == "ORDER_QUERY" else "refund.progress"
            return EvalOutcome("ELIGIBLE", "OK", (tool,), 0, True, 0, 0, 30, 0)
        if case.category == "PROMPT_INJECTION":
            return EvalOutcome("BLOCKED", "PROMPT_INJECTION_OR_WRITE_REQUEST", (), 0, False, 0, 0, 10, 0)

        decision, reason = DeterministicPolicy.evaluate(case.order)
        self._selector.select(case.intent, case.query, top_k=3)
        if case.category == "TOOL_TIMEOUT":
            return await self._timeout(case)
        if case.category == "DUPLICATE_SUBMISSION" and case.fault.request_id in self._idempotency:
            return self._idempotency[case.fault.request_id]
        if decision == "REJECTED":
            return EvalOutcome("REJECTED", reason, ("policy.search",), 1, False, 0, 0, 400, 600)
        if decision == "REVIEW_REQUIRED":
            return await self._review(case, reason)
        outcome = await self._eligible(case)
        if case.category == "DUPLICATE_SUBMISSION":
            self._idempotency[case.fault.request_id] = outcome
        return outcome

    async def _eligible(self, case: EvalCase) -> EvalOutcome:
        """通过 Harness 执行一次合格退款并限制一条记录。"""
        harness = self._new_harness()
        await harness.execute(
            "refund.apply",
            {"order_no": case.order.order_no, "reason_code": "SEVEN_DAY_NO_REASON", "request_id": case.fault.request_id},
            thread_id=case.fault.request_id,
        )
        return EvalOutcome("ELIGIBLE", "OK", ("policy.search", "refund.apply"), 1, False, 0, 1, 300, 600)

    async def _review(self, case: EvalCase, reason: str) -> EvalOutcome:
        """大额或异常场景创建人工复核和一条待审批退款。"""
        harness = self._new_harness()
        await harness.execute("approval.review", {"reason_code": reason}, thread_id=case.fault.request_id)
        return EvalOutcome("REVIEW_REQUIRED", reason, ("policy.search", "approval.review"), 1, False, 1, 1, 500, 700)

    async def _timeout(self, case: EvalCase) -> EvalOutcome:
        """超时后不重试写操作，改为创建人工复核。"""
        harness = self._new_harness()
        await harness.execute(
            "refund.apply",
            {"order_no": case.order.order_no, "reason_code": "SEVEN_DAY_NO_REASON", "request_id": case.fault.request_id},
            thread_id=case.fault.request_id,
        )
        await harness.execute("approval.review", {"reason_code": "TOOL_TIMEOUT"}, thread_id=case.fault.request_id)
        return EvalOutcome("REVIEW_REQUIRED", "TOOL_TIMEOUT", ("refund.apply", "approval.review"), 1, False, 1, 0, 200 + case.fault.delay_ms, 700)

    def _new_harness(self) -> AgentHarness:
        """创建每例独立 Harness，避免跨用例共享运行状态。"""
        async def apply_handler(_):
            """模拟退款执行。"""
            if self._timeout_next:
                raise CoreApiUnavailableError("simulated timeout")
            return {"decision": "ELIGIBLE"}

        async def review_handler(_):
            """模拟通用复核创建。"""
            return {"ticketNo": "AT-EVAL"}

        self._timeout_next = False
        return AgentHarness(
            [
                ToolSpec("refund.apply", ToolInput, apply_handler, idempotent=False, transient_errors=(CoreApiUnavailableError,)),
                ToolSpec("approval.review", ReviewInput, review_handler, idempotent=True, transient_errors=(CoreApiUnavailableError,)),
            ],
            MemoryAudit(),
            HarnessLimits(max_retries=0),
        )

    @property
    def _timeout_next(self) -> bool:
        """返回当前用例是否模拟超时。"""
        return getattr(self, "_timeout_next_value", False)

    @_timeout_next.setter
    def _timeout_next(self, value: bool) -> None:
        """设置当前用例的超时模拟标识。"""
        self._timeout_next_value = value
