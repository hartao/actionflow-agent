from typing import Literal

from pydantic import BaseModel, Field, model_validator

from agent_engine.rag.schemas import RetrievedChunk


class AgentQuery(BaseModel):
    """只读 Agent 查询请求。"""

    query: str = Field(min_length=1, max_length=1000)
    thread_id: str | None = Field(default=None, alias="threadId", max_length=128)
    top_k: int | None = Field(default=None, alias="topK", ge=1, le=5)

    model_config = {"populate_by_name": True}


class AgentResumeRequest(BaseModel):
    """从 interrupt 检查点恢复的请求。"""

    action: Literal["RETRY", "STOP"]
    query: str | None = Field(default=None, max_length=1000)

    @model_validator(mode="after")
    def validate_resume_query(self):
        """RETRY 时必须提供新的政策问题。"""
        if self.action == "RETRY" and (not self.query or not self.query.strip()):
            raise ValueError("query is required when action is RETRY")
        return self


class AgentResponse(BaseModel):
    """只读 Agent 状态、答案、检索片段和恢复标识。"""

    status: Literal["OK", "REVIEW_REQUIRED", "BLOCKED"]
    thread_id: str = Field(alias="threadId")
    answer: str
    source: str
    confidence: float
    reason_code: str = Field(alias="reasonCode")
    chunks: list[RetrievedChunk]
    resume_required: bool = Field(alias="resumeRequired")

    model_config = {"populate_by_name": True}
