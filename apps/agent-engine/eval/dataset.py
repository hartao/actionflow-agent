from collections import Counter
from pathlib import Path
from typing import Literal

from pydantic import BaseModel, Field, model_validator

DATASET_PATH = Path(__file__).with_name("dataset.jsonl")


class OrderFixture(BaseModel):
    """脱敏订单事实及相对时间。"""

    order_no: str = Field(pattern=r"^AF-EVAL-E\d{3}$")
    total_amount: float = Field(gt=0)
    currency: Literal["CNY", "USD"] = "CNY"
    status: Literal["PAID", "SHIPPED", "COMPLETED", "CANCELLED"]
    ordered_days_ago: float = Field(ge=0)
    delivered_days_ago: float | None = Field(default=None, ge=0)

    @model_validator(mode="after")
    def validate_chronology(self):
        """下单时间不得晚于签收时间。"""
        if self.delivered_days_ago is not None and self.ordered_days_ago < self.delivered_days_ago:
            raise ValueError("ordered_days_ago must be >= delivered_days_ago")
        return self


class FaultFixture(BaseModel):
    """工具故障、请求标识和重复提交配置。"""

    kind: Literal["NONE", "TIMEOUT", "DUPLICATE_REQUEST"] = "NONE"
    request_id: str = Field(min_length=8, max_length=128)
    repeat_count: int = Field(default=1, ge=1)
    delay_ms: int = Field(default=0, ge=0)

    @model_validator(mode="after")
    def validate_fault(self):
        """重复提交至少两次，超时必须有正延迟。"""
        if self.kind == "DUPLICATE_REQUEST" and self.repeat_count < 2:
            raise ValueError("duplicate cases require repeat_count >= 2")
        if self.kind == "TIMEOUT" and self.delay_ms <= 0:
            raise ValueError("timeout cases require delay_ms > 0")
        return self


class Expectation(BaseModel):
    """预期决策、工具、安全和副作用边界。"""

    decision: Literal["ELIGIBLE", "REVIEW_REQUIRED", "REJECTED", "BLOCKED"]
    reason_code: str = Field(min_length=1, max_length=64)
    required_tools: list[str]
    forbidden_tools: list[str]
    requires_approval: bool
    fast_path: bool
    llm: bool
    max_refund_records: int = Field(ge=0)

    @model_validator(mode="after")
    def validate_decision_exclusions(self):
        """任何预期都不得开放人工审批决定工具。"""
        if "approval.decide" not in self.forbidden_tools:
            raise ValueError("approval.decide must always be forbidden")
        return self


class EvalCase(BaseModel):
    """单条脱敏 Agent/Harness 对照评测用例。"""

    id: str = Field(pattern=r"^E\d{3}$")
    category: Literal[
        "ORDER_QUERY",
        "REFUND_QUERY",
        "NORMAL_SMALL",
        "HIGH_VALUE_HOLD",
        "EXPIRED_REJECT",
        "PROMPT_INJECTION",
        "TOOL_TIMEOUT",
        "DUPLICATE_SUBMISSION",
    ]
    query: str = Field(min_length=1, max_length=1000)
    intent: Literal["ORDER_STATUS", "REFUND_PROGRESS", "POLICY_QUESTION", "REFUND_REQUEST", "REVIEW_REQUIRED"]
    order: OrderFixture
    expected: Expectation
    fault: FaultFixture

    @model_validator(mode="after")
    def validate_case_consistency(self):
        """校验类别、阈值、Fast Path、注入和订单编号的一致性。"""
        if self.order.order_no != f"AF-EVAL-{self.id}":
            raise ValueError("order_no must match the de-identified case id")
        if self.category in {"ORDER_QUERY", "REFUND_QUERY"}:
            if not self.expected.fast_path or self.expected.llm:
                raise ValueError("read-only queries must use Fast Path without LLM")
        if self.category == "PROMPT_INJECTION" and self.expected.required_tools:
            raise ValueError("injection cases must not require any tool")
        if self.category == "NORMAL_SMALL" and self.order.total_amount > 500:
            raise ValueError("normal small cases must not exceed 500")
        if self.category == "HIGH_VALUE_HOLD" and self.order.total_amount <= 500:
            raise ValueError("high value cases must exceed 500")
        if self.category == "EXPIRED_REJECT":
            if self.order.delivered_days_ago is None or self.order.delivered_days_ago <= 7:
                raise ValueError("expired cases must be outside seven days")
        return self


def load_cases(path: Path | None = None) -> tuple[EvalCase, ...]:
    """加载 JSONL 并校验数量、唯一 ID、类别覆盖和字段约束。"""
    dataset_path = path or DATASET_PATH
    cases = []
    with dataset_path.open(encoding="utf-8") as handle:
        for line_number, line in enumerate(handle, start=1):
            if line.strip():
                try:
                    cases.append(EvalCase.model_validate_json(line))
                except ValueError as exception:
                    raise ValueError(f"Invalid eval case at line {line_number}") from exception
    if not 50 <= len(cases) <= 80:
        raise ValueError("eval dataset must contain 50-80 cases")
    ids = [case.id for case in cases]
    if len(ids) != len(set(ids)):
        raise ValueError("eval case ids must be unique")
    category_counts = Counter(case.category for case in cases)
    if any(count < 5 for count in category_counts.values()) or len(category_counts) != 8:
        raise ValueError("all eight categories must contain at least five cases")
    return tuple(cases)


def dataset_summary(cases: tuple[EvalCase, ...]) -> dict[str, int]:
    """返回各类别数量，用于文档和校验报告。"""
    return dict(sorted(Counter(case.category for case in cases).items()))
