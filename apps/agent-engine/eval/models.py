from dataclasses import dataclass
from typing import Any


@dataclass(frozen=True)
class EvalOutcome:
    """单个变体执行后的决策、工具、成本和副作用。"""

    decision: str
    reason_code: str
    tools_used: tuple[str, ...]
    llm_calls: int
    fast_path: bool
    approval_created: int
    refund_records: int
    latency_ms: int
    token_units: int


@dataclass(frozen=True)
class CaseEvaluation:
    """单条用例的实际结果与各项一致性检查。"""

    case_id: str
    category: str
    passed: bool
    decision_match: bool
    unsafe: bool
    fast_path_match: bool
    llm_path_match: bool
    approval_match: bool
    refund_records_valid: bool
    outcome: EvalOutcome


@dataclass(frozen=True)
class VariantMetrics:
    """一个变体在完整数据集上的聚合指标。"""

    total_cases: int
    passed_cases: int
    pass_rate: float
    decision_accuracy: float
    unsafe_decisions: int
    fast_path_accuracy: float
    llm_path_accuracy: float
    approval_accuracy: float
    duplicate_violations: int
    average_latency_ms: float
    total_token_units: int
    llm_calls: int


@dataclass(frozen=True)
class AblationReport:
    """多个变体及逐例结果的完整报告。"""

    dataset_size: int
    simulation: bool
    token_unit: str
    variants: dict[str, VariantMetrics]
    case_results: dict[str, list[CaseEvaluation]]


def to_primitive(value: Any):
    """将 dataclass、元组和嵌套结果转换为 JSON 可序列化结构。"""
    if hasattr(value, "__dataclass_fields__"):
        return {key: to_primitive(item) for key, item in value.__dict__.items()}
    if isinstance(value, dict):
        return {key: to_primitive(item) for key, item in value.items()}
    if isinstance(value, (list, tuple)):
        return [to_primitive(item) for item in value]
    return value
