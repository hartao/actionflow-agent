class CoreApiError(Exception):
    """Java 返回的可安全转发业务错误。"""

    def __init__(self, status_code: int, payload: dict):
        """保存 Java 状态码和可安全转发的错误内容。"""
        super().__init__(payload.get("message", "Core API error"))
        self.status_code = status_code
        self.payload = payload


class CoreApiUnavailableError(Exception):
    """Java 连接失败或内部认证配置不完整。"""
