from typing import Literal

from pydantic import BaseModel, Field


class RetrievalQuery(BaseModel):
    """政策检索请求。"""

    query: str = Field(min_length=1, max_length=1000)
    top_k: int | None = Field(default=None, alias="topK", ge=1, le=5)

    model_config = {"populate_by_name": True}


class RetrievedChunk(BaseModel):
    """返回给调用方的政策片段及分数。"""

    id: int
    policy_code: str = Field(alias="policyCode")
    policy_version: str = Field(alias="policyVersion")
    title: str
    content: str
    score: float

    model_config = {"populate_by_name": True}


class RetrievalResponse(BaseModel):
    """包含检索来源、置信度和人工降级原因的响应。"""

    status: Literal["OK", "REVIEW_REQUIRED"]
    source: Literal["VECTOR", "KEYWORD_FALLBACK", "NONE"]
    confidence: float
    policy_code: str | None = Field(default=None, alias="policyCode")
    reason_code: str = Field(alias="reasonCode")
    chunks: list[RetrievedChunk]

    model_config = {"populate_by_name": True}
