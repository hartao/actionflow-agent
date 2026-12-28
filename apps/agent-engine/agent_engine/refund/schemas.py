from typing import Literal
from uuid import uuid4

from pydantic import BaseModel, Field


class GuardedRefundRequest(BaseModel):
    """带政策查询的 ID-Only 退款申请请求。"""

    query: str = Field(min_length=1, max_length=1000)
    order_no: str = Field(alias="orderNo", min_length=1, max_length=64, pattern=r"^\S+$")
    reason_code: str = Field(default="SEVEN_DAY_NO_REASON", alias="reasonCode", max_length=64)
    request_id: str = Field(default_factory=lambda: str(uuid4()), alias="requestId", min_length=8, max_length=128)
    top_k: int | None = Field(default=None, alias="topK", ge=1, le=5)

    model_config = {"populate_by_name": True, "extra": "forbid"}


class RefundToolInput(BaseModel):
    """退款写工具的 ID-Only 输入。"""

    order_no: str
    reason_code: str
    request_id: str


class ReviewToolInput(BaseModel):
    """通用人工复核工具的输入。"""

    trace_id: str
    tool_call_id: str | None
    reason_code: str
    order_no: str | None
    tool_name: str
    message: str


class GuardedRefundResponse(BaseModel):
    """退款执行结果或人工降级结果。"""

    status: Literal["SUCCEEDED", "REVIEW_REQUIRED", "REJECTED", "FAILED", "BLOCKED"]
    decision: str
    reason_code: str = Field(alias="reasonCode")
    refund: dict | None = None
    approval_ticket_no: str | None = Field(default=None, alias="approvalTicketNo")
    trace_id: str = Field(alias="traceId")
    tool_call_id: str | None = Field(default=None, alias="toolCallId")
    attempts: int

    model_config = {"populate_by_name": True, "extra": "forbid"}
