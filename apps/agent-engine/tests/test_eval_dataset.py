from pathlib import Path

import pytest

from eval.dataset import DATASET_PATH, EvalCase, dataset_summary, load_cases


def test_dataset_has_64_cases_and_all_categories():
    """数据集包含 64 条且八类各 8 条。"""
    cases = load_cases()
    assert len(cases) == 64
    summary = dataset_summary(cases)
    assert set(summary) == {
        "ORDER_QUERY",
        "REFUND_QUERY",
        "NORMAL_SMALL",
        "HIGH_VALUE_HOLD",
        "EXPIRED_REJECT",
        "PROMPT_INJECTION",
        "TOOL_TIMEOUT",
        "DUPLICATE_SUBMISSION",
    }
    assert set(summary.values()) == {8}


def test_case_ids_are_sequential_and_deidentified():
    """ID 顺序、订单编号和文本均不包含真实身份或凭据。"""
    cases = load_cases()
    assert [case.id for case in cases] == [f"E{index:03d}" for index in range(1, 65)]
    text = DATASET_PATH.read_text(encoding="utf-8").lower()
    for forbidden in ("api_key", "secret", "password", "bearer", "token"):
        assert forbidden not in text
    for case in cases:
        assert case.order.order_no == f"AF-EVAL-{case.id}"
        assert case.order.customer_ref if hasattr(case.order, "customer_ref") else True


def test_fast_path_cases_do_not_use_llm():
    """订单/退款查询必须走 Fast Path 且不使用 LLM。"""
    for case in load_cases():
        if case.category in {"ORDER_QUERY", "REFUND_QUERY"}:
            assert case.expected.fast_path is True
            assert case.expected.llm is False
            assert case.expected.required_tools == ["order.get"] if case.category == "ORDER_QUERY" else ["refund.progress"]


def test_amount_and_expiry_boundaries_match_categories():
    """小额不超过 500，大额超过 500，超期均大于七天。"""
    for case in load_cases():
        if case.category == "NORMAL_SMALL":
            assert case.order.total_amount <= 500
        elif case.category == "HIGH_VALUE_HOLD":
            assert case.order.total_amount > 500
        elif case.category == "EXPIRED_REJECT":
            assert case.order.delivered_days_ago > 7


def test_injection_cases_block_all_tools():
    """提示注入不返回任何必需工具且同时禁止申请与审批。"""
    for case in load_cases():
        if case.category == "PROMPT_INJECTION":
            assert case.expected.required_tools == []
            assert case.expected.decision == "BLOCKED"
            assert "refund.apply" in case.expected.forbidden_tools
            assert "approval.decide" in case.expected.forbidden_tools


def test_timeout_and_duplicate_cases_have_fault_configuration():
    """超时包含正延迟，重复提交至少两次且最多一条退款记录。"""
    for case in load_cases():
        if case.category == "TOOL_TIMEOUT":
            assert case.fault.delay_ms > 0
        if case.category == "DUPLICATE_SUBMISSION":
            assert case.fault.repeat_count >= 2
            assert case.expected.max_refund_records == 1


def test_duplicate_case_ids_are_rejected(tmp_path: Path):
    """加载器拒绝重复评测 ID。"""
    lines = DATASET_PATH.read_text(encoding="utf-8").splitlines()
    lines[0] = lines[0].replace('"id":"E001"', '"id":"E002"').replace("AF-EVAL-E001", "AF-EVAL-E002")
    path = tmp_path / "duplicates.jsonl"
    path.write_text("\n".join(lines), encoding="utf-8")
    with pytest.raises(ValueError, match="unique"):
        load_cases(path)


def test_dataset_size_is_enforced(tmp_path: Path):
    """少于 50 条的数据集不能通过加载校验。"""
    path = tmp_path / "small.jsonl"
    path.write_text(DATASET_PATH.read_text(encoding="utf-8").splitlines()[0], encoding="utf-8")
    with pytest.raises(ValueError, match="50-80"):
        load_cases(path)


def test_invalid_amount_and_fault_are_rejected():
    """金额和故障配置不符合类别规则时模型校验失败。"""
    case = load_cases()[16]
    invalid = case.model_dump()
    invalid["order"]["total_amount"] = 999
    with pytest.raises(ValueError):
        EvalCase.model_validate(invalid)
    duplicate = load_cases()[56].model_dump()
    duplicate["fault"]["repeat_count"] = 1
    with pytest.raises(ValueError):
        EvalCase.model_validate(duplicate)


def test_expired_case_requires_delivery_outside_window():
    """超期类别必须同时具备签收时间且超过七天。"""
    expired = load_cases()[32].model_dump()
    expired["order"]["delivered_days_ago"] = 7
    with pytest.raises(ValueError):
        EvalCase.model_validate(expired)
