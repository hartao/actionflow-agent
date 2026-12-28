from dataclasses import dataclass


@dataclass(frozen=True)
class PolicyChunk:
    """PostgreSQL 政策片段及检索分数。"""

    id: int
    policy_code: str
    policy_version: str
    title: str
    content: str
    score: float = 0.0
