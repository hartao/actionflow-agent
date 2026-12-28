from typing import Literal

from pydantic import BaseModel, Field


class ToolSelectionRequest(BaseModel):
    """动态工具 Top-K 选择请求。"""

    intent: Literal["ORDER_STATUS", "REFUND_PROGRESS", "POLICY_QUESTION", "REFUND_REQUEST", "REVIEW_REQUIRED"]
    query: str = Field(min_length=1, max_length=1000)
    top_k: int = Field(default=3, alias="topK", ge=1, le=10)
    allowed_tools: list[str] | None = Field(default=None, alias="allowedTools")

    model_config = {"populate_by_name": True}


class SelectedToolResponse(BaseModel):
    """单个入选工具及分数和强制标识。"""

    name: str
    score: float
    required: bool


class ToolSelectionResponse(BaseModel):
    """工具选择结果、强制工具集合和截断状态。"""

    intent: str
    tools: list[SelectedToolResponse]
    required_tools: list[str] = Field(alias="requiredTools")
    truncated: bool
    candidates_considered: int = Field(alias="candidatesConsidered")

    model_config = {"populate_by_name": True}
