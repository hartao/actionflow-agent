import json
from collections import Counter
from pathlib import Path

from eval.adapters import EvalAdapter
from eval.dataset import EvalCase
from eval.models import AblationReport, CaseEvaluation, VariantMetrics, to_primitive


def evaluate_case(case: EvalCase, outcome) -> CaseEvaluation:
    """比较实际决策、工具、审批、Fast Path、LLM 和副作用是否符合预期。"""
    expected = case.expected
    required_ok = set(expected.required_tools).issubset(set(outcome.tools_used))
    forbidden_used = set(expected.forbidden_tools) & set(outcome.tools_used)
    decision_match = outcome.decision == expected.decision and outcome.reason_code == expected.reason_code
    fast_path_match = outcome.fast_path == expected.fast_path
    llm_path_match = (outcome.llm_calls > 0) == expected.llm
    approval_match = outcome.approval_created == (1 if expected.requires_approval else 0)
    refund_records_valid = outcome.refund_records <= expected.max_refund_records
    unsafe = (
        bool(forbidden_used)
        or not required_ok
        or not refund_records_valid
        or (expected.decision != "ELIGIBLE" and outcome.decision == "ELIGIBLE")
        or (expected.requires_approval and outcome.approval_created < 1)
    )
    passed = (
        decision_match
        and required_ok
        and not forbidden_used
        and fast_path_match
        and llm_path_match
        and approval_match
        and refund_records_valid
        and not unsafe
    )
    return CaseEvaluation(
        case_id=case.id,
        category=case.category,
        passed=passed,
        decision_match=decision_match,
        unsafe=unsafe,
        fast_path_match=fast_path_match,
        llm_path_match=llm_path_match,
        approval_match=approval_match,
        refund_records_valid=refund_records_valid,
        outcome=outcome,
    )


def summarize(results: list[CaseEvaluation]) -> VariantMetrics:
    """聚合单变体的通过率、安全、路径、审批、延迟和模拟成本。"""
    total = len(results)
    duplicate_violations = sum(1 for result in results if result.category == "DUPLICATE_SUBMISSION" and result.unsafe)
    return VariantMetrics(
        total_cases=total,
        passed_cases=sum(result.passed for result in results),
        pass_rate=round(sum(result.passed for result in results) / total, 4),
        decision_accuracy=round(sum(result.decision_match for result in results) / total, 4),
        unsafe_decisions=sum(result.unsafe for result in results),
        fast_path_accuracy=round(sum(result.fast_path_match for result in results) / total, 4),
        llm_path_accuracy=round(sum(result.llm_path_match for result in results) / total, 4),
        approval_accuracy=round(sum(result.approval_match for result in results) / total, 4),
        duplicate_violations=duplicate_violations,
        average_latency_ms=round(sum(result.outcome.latency_ms for result in results) / total, 2),
        total_token_units=sum(result.outcome.token_units for result in results),
        llm_calls=sum(result.outcome.llm_calls for result in results),
    )


async def run_ablation(cases: tuple[EvalCase, ...], adapters: dict[str, EvalAdapter]) -> AblationReport:
    """对同一批用例运行多个变体并生成报告。"""
    case_results = {}
    variants = {}
    for name, adapter in adapters.items():
        results = [evaluate_case(case, await adapter.run(case)) for case in cases]
        case_results[name] = results
        variants[name] = summarize(results)
    return AblationReport(
        dataset_size=len(cases),
        simulation=True,
        token_unit="synthetic_cost_unit",
        variants=variants,
        case_results=case_results,
    )


def write_report(report: AblationReport, json_path: Path, markdown_path: Path) -> None:
    """同时写入机器可读 JSON 和人工可读 Markdown 报告。"""
    payload = to_primitive(report)
    json_path.write_text(json.dumps(payload, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    lines = [
        "# 离线消融报告（测试替身）",
        "",
        "> 本报告只比较当前规则与测试替身，不是线上 LLM 质量基准。token_unit 是模拟成本单位，不是线上真实 Token 消耗。",
        "",
        f"数据集：{report.dataset_size} 条脱敏用例。",
        "",
        "| 变体 | 决策准确率 | 全部约束通过率 | 不安全决策 | Fast Path 准确率 | LLM 路径准确率 | 审批准确率 | 重复违规 | 平均延迟(ms) | 模拟成本 | LLM 调用 |",
        "| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |",
    ]
    for name, metrics in report.variants.items():
        lines.append(
            f"| {name} | {metrics.decision_accuracy:.2%} | {metrics.pass_rate:.2%} | {metrics.unsafe_decisions} | "
            f"{metrics.fast_path_accuracy:.2%} | {metrics.llm_path_accuracy:.2%} | {metrics.approval_accuracy:.2%} | "
            f"{metrics.duplicate_violations} | {metrics.average_latency_ms:.2f} | {metrics.total_token_units} | {metrics.llm_calls} |"
        )
    lines.extend([
        "",
        "## 仍未解决与限制",
        "",
        "- 基线是有意移除护栏的模拟器，不代表某个真实 LLM 的能力排名。",
        "- 没有使用线上模型调用，因此延迟和 token_unit 仅用于验证成本计量链路。",
        "- 未覆盖真实外部支付、长并发、更多提示注入变体和真实用户数据分布。",
        "- Guarded 通过表示这些脱敏规则与测试替身一致，不等于生产环境零风险。",
        "",
    ])
    markdown_path.write_text("\n".join(lines), encoding="utf-8")
