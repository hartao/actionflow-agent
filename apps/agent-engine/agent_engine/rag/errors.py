class EmbeddingUnavailableError(Exception):
    """Embedding 服务连接或响应失败。"""


class EmbeddingDimensionError(Exception):
    """实测向量维度与表结构配置不一致。"""

    def __init__(self, expected: int, actual: int):
        """保存预期和实际维度，便于清晰定位配置错误。"""
        super().__init__(f"Expected {expected} dimensions but got {actual}")
        self.expected = expected
        self.actual = actual


class RetrievalUnavailableError(Exception):
    """PostgreSQL 政策检索暂时不可用。"""
