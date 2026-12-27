from pathlib import Path

from pydantic import SecretStr
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    """FastAPI、Java 地址和内部服务认证配置。"""

    core_api_base_url: str = "http://127.0.0.1:8080"
    core_api_username: str = ""
    core_api_password: SecretStr = SecretStr("")
    core_api_access_token: SecretStr = SecretStr("")
    core_api_timeout_seconds: float = 3.0

    model_config = SettingsConfigDict(
        env_file=Path(__file__).resolve().parents[3] / ".env",
        extra="ignore",
    )

    @property
    def normalized_core_api_base_url(self) -> str:
        """返回不带尾部斜杠的 Java 基础地址。"""
        return self.core_api_base_url.rstrip("/")
