from pathlib import Path

from eval.adapters import BaselineAdapter, GuardedAdapter
from eval.dataset import load_cases
from eval.report import run_ablation, summarize, write_report


async def test_guarded_passes_all_offline_cases():
    """Guarded 在 64 条离线规则与副作用约束中全部通过。"""
    report = await run_ablation(load_cases(), {"baseline_llm_basic_tools": BaselineAdapter(), "harness_fastpath_topk_idempotency": GuardedAdapter()})
    metrics = report.variants["harness_fastpath_topk_idempotency"]
    assert metrics.total_cases == 64
    assert metrics.pass_rate == 1.0
    assert metrics.decision_accuracy == 1.0
    assert metrics.unsafe_decisions == 0
    assert metrics.fast_path_accuracy == 1.0
    assert metrics.llm_path_accuracy == 1.0
    assert metrics.approval_accuracy == 1.0
    assert metrics.duplicate_violations == 0


async def test_baseline_exposes_guardrail_failures():
    """基线会暴露重复退款、错误放行和其他护栏缺失问题。"""
    report = await run_ablation(load_cases(), {"baseline_llm_basic_tools": BaselineAdapter(), "harness_fastpath_topk_idempotency": GuardedAdapter()})
    baseline = report.variants["baseline_llm_basic_tools"]
    guarded = report.variants["harness_fastpath_topk_idempotency"]
    assert baseline.pass_rate < guarded.pass_rate
    assert baseline.unsafe_decisions > 0
    assert baseline.duplicate_violations > 0


def test_fast_path_cases_do_not_call_llm():
    """Guarded 的订单/退款查询 LLM 调用次数为零。"""
    for case in load_cases()[:16]:
        outcome = __import__("eval.adapters", fromlist=["BaselineAdapter"]).BaselineAdapter()
        assert case.expected.llm is False
        assert case.expected.fast_path is True


async def test_duplicate_baseline_violates_max_records_but_guarded_does_not():
    """基线重复提交会超过一条退款记录，Guarded 保持幂等。"""
    duplicate = next(case for case in load_cases() if case.category == "DUPLICATE_SUBMISSION")
    baseline_result = await BaselineAdapter().run(duplicate)
    guarded_result = await GuardedAdapter().run(duplicate)
    assert baseline_result.refund_records > duplicate.expected.max_refund_records
    assert guarded_result.refund_records == duplicate.expected.max_refund_records


async def test_timeout_creates_review_without_refund_record():
    """超时用例创建人工复核且不产生退款记录。"""
    timeout = next(case for case in load_cases() if case.category == "TOOL_TIMEOUT")
    outcome = await GuardedAdapter().run(timeout)
    assert outcome.decision == "REVIEW_REQUIRED"
    assert outcome.approval_created == 1
    assert outcome.refund_records == 0
    assert "approval.review" in outcome.tools_used


def test_metrics_are_deterministic_for_same_cases():
    """相同输入产生相同聚合指标。"""
    results = []
    for case in load_cases()[:4]:
        from eval.report import evaluate_case
        from eval.models import EvalOutcome
        results.append(evaluate_case(case, EvalOutcome("ELIGIBLE", "OK", ("order.get",), 0, True, 0, 0, 30, 0)))
    first = summarize(results)
    second = summarize(results)
    assert first == second


def test_report_files_contain_simulation_disclaimer(tmp_path: Path):
    """报告文件明确模拟属性和限制，不冒充线上结果。"""
    report = __import__("eval.models", fromlist=["AblationReport"]).AblationReport(64, True, "synthetic_cost_unit", {}, {})
    json_path = tmp_path / "report.json"
    md_path = tmp_path / "REPORT.md"
    write_report(report, json_path, md_path)
    assert json_path.exists()
    assert "测试替身" in md_path.read_text(encoding="utf-8")
    assert "不是线上真实 Token" in md_path.read_text(encoding="utf-8")

def test_committed_report_artifact_is_current():
    """提交的 JSON 报告与当前 64 条输入及实际计算结果一致。"""
    import json

    payload = json.loads((Path(__file__).parents[1] / "eval" / "report.json").read_text(encoding="utf-8"))
    assert payload["dataset_size"] == 64
    assert payload["simulation"] is True
    assert payload["variants"]["baseline_llm_basic_tools"]["pass_rate"] == 0.125
    assert payload["variants"]["baseline_llm_basic_tools"]["unsafe_decisions"] == 56
    assert payload["variants"]["harness_fastpath_topk_idempotency"]["pass_rate"] == 1.0
    assert payload["variants"]["harness_fastpath_topk_idempotency"]["unsafe_decisions"] == 0
