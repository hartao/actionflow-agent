import pytest
from fastapi.testclient import TestClient

from agent_engine.main import app
from harness.topk import ToolSelector


def test_order_status_keeps_order_tool():
    """订单意图保留订单查询，不提供退款写工具。"""
    selection = ToolSelector().select("ORDER_STATUS", "查询订单状态", top_k=1)
    assert selection.tools[0].name == "order.get"
    assert selection.tools[0].required is True
    assert "refund.apply" not in {tool.name for tool in selection.tools}


def test_refund_request_keeps_policy_and_review_even_topk_one():
    """退款申请即使 topK=1，也保留政策和人工复核两个强制工具。"""
    selection = ToolSelector().select("REFUND_REQUEST", "申请大额退款", top_k=1)
    names = {tool.name for tool in selection.tools}
    assert names >= {"policy.search", "approval.review"}
    assert selection.truncated is True


def test_review_required_keeps_review_and_hides_approval_decision():
    """人工复核场景保留 review，但不向 Agent 提供审批决定工具。"""
    selection = ToolSelector().select("REVIEW_REQUIRED", "工具失败需要人工审批", top_k=2)
    names = {tool.name for tool in selection.tools}
    assert "approval.review" in names
    assert "approval.decide" not in names


def test_allowed_tools_cannot_be_expanded():
    """外部白名单缺少 review 时，选择器不能自行补充或放开申请。"""
    selection = ToolSelector().select(
        "REFUND_REQUEST",
        "申请退款",
        top_k=3,
        allowed_tools={"policy.search"},
    )
    names = {tool.name for tool in selection.tools}
    assert names == {"policy.search"}
    assert "refund.apply" not in names


def test_invalid_intent_is_rejected():
    """未知意图直接失败，不退化为任意工具调用。"""
    with pytest.raises(ValueError):
        ToolSelector().select("UNKNOWN", "退款")


def test_invalid_topk_is_rejected():
    """topK 必须为正数。"""
    with pytest.raises(ValueError):
        ToolSelector().select("ORDER_STATUS", "订单", top_k=0)


def test_required_tool_recall_on_evaluation_cases():
    """九个场景中的强制工具召回率必须为 100%。"""
    cases = [
        ("ORDER_STATUS", "查订单状态", {"order.get"}),
        ("ORDER_STATUS", "订单现在什么状态", {"order.get"}),
        ("REFUND_PROGRESS", "退款到哪了", {"refund.progress"}),
        ("POLICY_QUESTION", "七天无理由退货", {"policy.search"}),
        ("POLICY_QUESTION", "高风险人工复核政策", {"policy.search"}),
        ("REFUND_REQUEST", "申请退款", {"policy.search", "approval.review"}),
        ("REFUND_REQUEST", "大额退款", {"policy.search", "approval.review"}),
        ("REVIEW_REQUIRED", "工具超时", {"approval.review"}),
        ("REVIEW_REQUIRED", "低置信度", {"approval.review"}),
    ]
    selector = ToolSelector()
    hit = 0
    for intent, query, expected in cases:
        selected = {tool.name for tool in selector.select(intent, query, top_k=3).tools}
        hit += len(expected & selected)
    recall = hit / sum(len(expected) for _, _, expected in cases)
    assert recall == 1.0


def test_tool_selection_api_returns_required_tools():
    """工具选择 API 返回强制工具集合，不包含 approval.decide。"""
    with TestClient(app) as client:
        response = client.post(
            "/api/tools/select",
            json={"intent": "REFUND_REQUEST", "query": "申请大额退款", "topK": 1},
        )
    assert response.status_code == 200
    payload = response.json()
    assert set(payload["requiredTools"]) == {"policy.search", "approval.review"}
    assert "approval.decide" not in {tool["name"] for tool in payload["tools"]}
