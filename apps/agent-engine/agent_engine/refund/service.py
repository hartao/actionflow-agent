from harness.audit import AuditRepository
from harness.core import AgentHarness
from harness.models import HarnessLimits, ToolResult, ToolSpec
from agent_engine.fastpath.errors import CoreApiUnavailableError
from agent_engine.rag.service import PolicyRetrievalService
from agent_engine.refund.schemas import (
    GuardedRefundRequest,
    GuardedRefundResponse,
    RefundToolInput,
    ReviewToolInput,
)


class GuardedRefundService:
    """先检索政策，再通过 Harness 调 Java 写接口，并在失败时创建人工复核。"""

    def __init__(self, core_api, retrieval_service: PolicyRetrievalService, audit: AuditRepository, limits: HarnessLimits | None = None):
        """初始化共享客户端、检索、审计和每次运行独立的 Harness 配置。"""
        self._core_api = core_api
        self._retrieval_service = retrieval_service
        self._audit = audit
        self._limits = limits
        self._tools = [
            ToolSpec(
                "refund.apply",
                RefundToolInput,
                self._apply_tool,
                idempotent=False,
                transient_errors=(CoreApiUnavailableError,),
            ),
            ToolSpec(
                "approval.review",
                ReviewToolInput,
                self._review_tool,
                idempotent=True,
                transient_errors=(CoreApiUnavailableError,),
            ),
        ]

    def _new_harness(self) -> AgentHarness:
        """每次申请创建独立运行状态，避免共享截止时间、步数和失败计数。"""
        return AgentHarness(self._tools, self._audit, self._limits)

    async def apply(self, request: GuardedRefundRequest) -> GuardedRefundResponse:
        """先检查政策置信度，再执行受控退款或人工降级。"""
        harness = self._new_harness()
        retrieval = await self._retrieval_service.retrieve(request.query, request.top_k)
        if retrieval.status != "OK":
            return await self._review(request, "LOW_CONFIDENCE", harness=harness)

        result = await harness.execute(
            "refund.apply",
            {
                "order_no": request.order_no,
                "reason_code": request.reason_code,
                "request_id": request.request_id,
            },
            thread_id=request.request_id,
        )
        if result.status == "SUCCEEDED":
            payload = result.value
            decision = payload["decision"]
            status = {
                "ELIGIBLE": "SUCCEEDED",
                "REVIEW_REQUIRED": "REVIEW_REQUIRED",
                "REJECTED": "REJECTED",
            }[decision]
            return GuardedRefundResponse(
                status=status,
                decision=decision,
                reasonCode=payload["policyReasonCode"],
                refund=payload,
                approvalTicketNo=payload.get("approvalTicketNo"),
                traceId=harness.trace_id,
                toolCallId=result.tool_call_id,
                attempts=result.attempts,
            )
        # refund.apply 明确禁止自动重试，包括超时后结果未知的情况。
        return await self._review(request, result.error_code or "TOOL_FAILED", harness, result)

    async def _apply_tool(self, validated: RefundToolInput) -> dict:
        """仅调用一次 Java 退款申请接口。"""
        return await self._core_api.apply_refund(
            validated.order_no,
            validated.reason_code,
            validated.request_id,
        )

    async def _review(
        self,
        request: GuardedRefundRequest,
        reason_code: str,
        harness: AgentHarness,
        result: ToolResult | None = None,
    ) -> GuardedRefundResponse:
        """通过幂等复核工具创建人工工单，避免失败后静默放行。"""
        mapped_reason = self._review_reason(reason_code)
        tool_call_id = result.tool_call_id if result else None
        review = await harness.execute(
            "approval.review",
            {
                "trace_id": harness.trace_id,
                "tool_call_id": tool_call_id,
                "reason_code": mapped_reason,
                "order_no": request.order_no,
                "tool_name": "refund.apply" if result else "policy-retrieval",
                "message": "Guarded refund requires manual review",
            },
            thread_id=request.request_id,
        )
        if review.status != "SUCCEEDED":
            return GuardedRefundResponse(
                status="FAILED",
                decision="REVIEW_CREATION_FAILED",
                reasonCode=review.error_code or "REVIEW_CREATION_FAILED",
                traceId=harness.trace_id,
                toolCallId=review.tool_call_id,
                attempts=review.attempts,
            )
        return GuardedRefundResponse(
            status="REVIEW_REQUIRED",
            decision="REVIEW_REQUIRED",
            reasonCode=mapped_reason,
            approvalTicketNo=review.value["ticketNo"],
            traceId=harness.trace_id,
            toolCallId=tool_call_id,
            attempts=result.attempts if result else 0,
        )

    async def _review_tool(self, validated: ReviewToolInput) -> dict:
        """调用 Java 通用人工复核接口。"""
        return await self._core_api.create_review(
            validated.trace_id,
            validated.tool_call_id,
            validated.reason_code,
            validated.order_no,
            validated.tool_name,
            validated.message,
        )

    @staticmethod
    def _review_reason(reason_code: str) -> str:
        """将 Harness 错误映射为 Java 通用复核原因枚举。"""
        if reason_code in {"LOW_CONFIDENCE", "NO_POLICY_MATCH", "ANSWER_SERVICE_UNAVAILABLE"}:
            return reason_code
        if reason_code in {"TOOL_NOT_ALLOWED", "VALIDATION_FAILED", "CONSECUTIVE_FAILURES", "MAX_STEPS_EXCEEDED"}:
            return reason_code
        if "TIMEOUT" in reason_code:
            return "TOOL_TIMEOUT"
        return "TOOL_FAILED"
