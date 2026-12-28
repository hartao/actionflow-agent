from typing import TypedDict

from agent_engine.rag.schemas import RetrievedChunk


class AgentState(TypedDict, total=False):
    """只读 Agent 图状态，全部可序列化以支持检查点。"""

    query: str
    top_k: int | None
    status: str
    source: str
    confidence: float
    reason_code: str
    answer: str
    chunks: list[RetrievedChunk]
    resume_action: str
