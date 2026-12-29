import httpx
import pytest
from fastapi.testclient import TestClient
from pydantic import ValidationError

from agent_engine.fastpath.errors import CoreApiUnavailableError
from agent_engine.main import app, get_guarded_refund_service
from agent_engine.rag.schemas import RetrievalResponse
from agent_engine.refund.schemas import GuardedRefundRequest, GuardedRefundResponse
from agent_engine.refund.service import GuardedRefundService
from harness.models import HarnessLimits
from tests.test_harness import MemoryAudit


class FakeCoreApi:
    """模拟 Java 退款和通用复核接口。"""

    def __init__(self, decision="ELIGIBLE"):
        """初始化决策、调用记录和可选异常。"""
        self.decision = decision
        self.apply_calls = []
        self.review_calls = []
        self.apply_error = None
        self.review_error = None

    async def apply_refund(self, order_no, reason_code, request_id):
        """返回 Java 退款结果或抛出异常。"""
        self.apply_calls.append((order_no, reason_code, request_id))
        if self.apply_error:
            raise self.apply_error
        return {
            "refundNo": "RF-TEST" if self.decision != "REJECTED" else None,
            "orderNo": order_no,
            "status": "APPROVED" if self.decision == "ELIGIBLE" else "PENDING_APPROVAL" if self.decision == "REVIEW_REQUIRED" else "REJECTED",
            "decision": self.decision,
            "policyReasonCode": "OK" if self.decision == "ELIGIBLE" else "AMOUNT_LIMIT_EXCEEDED" if self.decision == "REVIEW_REQUIRED" else "DELIVERY_WINDOW_EXPIRED",
            "requestReasonCode": reason_code,
            "amount": 199.0,
            "approvalTicketNo": "AT-JAVA" if self.decision == "REVIEW_REQUIRED" else None,
        }

    async def create_review(self, trace_id, tool_call_id, reason_code, order_no, tool_name, message):
        """返回确定性通用复核工单或抛出异常。"""
        self.review_calls.append({
            "traceId": trace_id,
            "toolCallId": tool_call_id,
            "reasonCode": reason_code,
            "orderNo": order_no,
            "toolName": tool_name,
            "message": message,
        })
        if self.review_error:
            raise self.review_error
        return {"ticketNo": "AT-TEST", "status": "PENDING"}


class FakeRetrieval:
    """返回指定政策检索状态。"""

    def __init__(self, status="OK"):
        """初始化检索状态。"""
        self.status = status

    async def retrieve(self, query, top_k=None):
        """返回固定检索响应。"""
        return RetrievalResponse(
            status=self.status,
            source="VECTOR" if self.status == "OK" else "NONE",
            confidence=0.9 if self.status == "OK" else 0.0,
            policyCode="REFUND-DEMO" if self.status == "OK" else None,
            reasonCode="OK" if self.status == "OK" else "LOW_CONFIDENCE",
            chunks=[],
        )


def request():
    """创建有效的退款请求。"""
    return GuardedRefundRequest(query="七天无理由退货", orderNo="A-1", requestId="request-1")


def service(core, retrieval=None):
    """使用最大两次重试配置创建服务，验证 refund.apply 仍不重试。"""
    return GuardedRefundService(core, retrieval or FakeRetrieval(), MemoryAudit(), HarnessLimits(max_retries=2))


async def test_low_confidence_creates_review_without_refund_call():
    """低置信度直接创建人工复核，不调用退款。"""
    core = FakeCoreApi()
    response = await service(core, FakeRetrieval("REVIEW_REQUIRED")).apply(request())
    assert response.status == "REVIEW_REQUIRED"
    assert response.approval_ticket_no == "AT-TEST"
    assert core.apply_calls == []
    assert core.review_calls[0]["reasonCode"] == "LOW_CONFIDENCE"


async def test_eligible_java_result_returns_success():
    """Java 返回 ELIGIBLE 时直接成功，不再创建通用复核。"""
    core = FakeCoreApi()
    response = await service(core).apply(request())
    assert response.status == "SUCCEEDED"
    assert response.refund["refundNo"] == "RF-TEST"
    assert core.review_calls == []


async def test_java_review_result_is_returned_without_second_review():
    """Java 已创建审批时不重复创建通用复核。"""
    core = FakeCoreApi("REVIEW_REQUIRED")
    response = await service(core).apply(request())
    assert response.status == "REVIEW_REQUIRED"
    assert response.approval_ticket_no == "AT-JAVA"
    assert core.review_calls == []


async def test_java_rejection_is_not_retried_or_escalated():
    """Java 确定性拒绝不自动重试，也不额外升级。"""
    core = FakeCoreApi("REJECTED")
    response = await service(core).apply(request())
    assert response.status == "REJECTED"
    assert len(core.apply_calls) == 1
    assert core.review_calls == []


async def test_tool_failure_is_not_retried_and_creates_review():
    """工具超时/连接失败只调用一次，并创建人工复核。"""
    core = FakeCoreApi()
    core.apply_error = CoreApiUnavailableError("timeout")
    response = await service(core).apply(request())
    assert response.status == "REVIEW_REQUIRED"
    assert response.approval_ticket_no == "AT-TEST"
    assert len(core.apply_calls) == 1
    assert core.review_calls[0]["reasonCode"] == "TOOL_FAILED"


async def test_review_failure_is_not_silent_success():
    """复核创建失败时返回 FAILED，不伪装成功。"""
    core = FakeCoreApi()
    core.apply_error = CoreApiUnavailableError("timeout")
    core.review_error = CoreApiUnavailableError("review unavailable")
    response = await service(core).apply(request())
    assert response.status == "FAILED"
    assert response.decision == "REVIEW_CREATION_FAILED"


async def test_each_request_has_independent_harness_state():
    """连续两次申请不共享截止时间、失败计数或 traceId。"""
    core = FakeCoreApi()
    guarded = service(core)
    first = await guarded.apply(request())
    second = await guarded.apply(
        GuardedRefundRequest(query="七天无理由退货", orderNo="A-1", requestId="request-2")
    )
    assert first.status == "SUCCEEDED"
    assert second.status == "SUCCEEDED"
    assert first.trace_id != second.trace_id

def test_request_rejects_model_supplied_amount():
    """请求包含模型金额时在 Pydantic 层直接拒绝。"""
    with pytest.raises(ValidationError):
        GuardedRefundRequest(query="退货", orderNo="A-1", requestId="request-1", amount=0.01)


def test_guarded_refund_api_maps_response():
    """退款 API 正确返回 GuardedRefundResponse。"""
    class FakeService:
        """提供固定退款响应。"""

        async def apply(self, request):
            """返回成功结果。"""
            return GuardedRefundResponse(
                status="SUCCEEDED",
                decision="ELIGIBLE",
                reasonCode="OK",
                traceId="trace-api",
                toolCallId="call-api",
                attempts=1,
            )

    app.dependency_overrides[get_guarded_refund_service] = lambda: FakeService()
    with TestClient(app) as client:
        response = client.post(
            "/api/guarded-refunds/apply",
            json={"query": "七天无理由退货", "orderNo": "A-1", "requestId": "request-api"},
        )
    app.dependency_overrides.clear()
    assert response.status_code == 200
    assert response.json()["status"] == "SUCCEEDED"
    assert response.json()["traceId"] == "trace-api"


async def test_core_api_does_not_retry_refund_on_network_error():
    """CoreApiClient 网络失败时不重放退款 POST。"""
    from agent_engine.config import Settings
    from agent_engine.fastpath.core_api import CoreApiClient

    calls = 0
    def handler(request):
        """模拟 Java 网络连接失败并记录请求次数。"""
        nonlocal calls
        calls += 1
        raise httpx.ConnectError("unavailable")

    client = CoreApiClient(Settings(core_api_base_url="http://core.test", core_api_username="service-user", core_api_password="service-password"))
    await client.close()
    client._client = httpx.AsyncClient(transport=httpx.MockTransport(handler), base_url="http://core.test")
    try:
        with pytest.raises(CoreApiUnavailableError):
            await client.apply_refund("A-1", "SEVEN_DAY_NO_REASON", "req-1")
        assert calls == 1
    finally:
        await client.close()
