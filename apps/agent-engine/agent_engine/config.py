from pathlib import Path
from urllib.parse import quote_plus

from pydantic import SecretStr
from pydantic_settings import BaseSettings, SettingsConfigDict


def _env_file_path() -> Path:
    """向上查找项目 .env；容器没有该文件时返回 /app/.env 作为可忽略默认值。"""
    source = Path(__file__).resolve()
    for parent in source.parents:
        candidate = parent / ".env"
        if candidate.is_file():
            return candidate
    return source.parents[1] / ".env"


class Settings(BaseSettings):
    """FastAPI、Java、PostgreSQL 和 OpenAI 兼容服务配置。"""

    core_api_base_url: str = "http://127.0.0.1:8080"
    core_api_username: str = ""
    core_api_password: SecretStr = SecretStr("")
    core_api_access_token: SecretStr = SecretStr("")
    core_api_timeout_seconds: float = 3.0

    openai_base_url: str = ""
    openai_api_key: SecretStr = SecretStr("")
    openai_chat_model: str = ""
    openai_embedding_model: str = ""
    openai_timeout_seconds: float = 30.0
    openai_embedding_dimension: int = 1024
    retrieval_vector_threshold: float = 0.65
    retrieval_top_k: int = 3

    postgres_host: str = "127.0.0.1"
    postgres_port: int = 5432
    postgres_db: str = "actionflow"
    postgres_user: str = "actionflow"
    postgres_password: SecretStr = SecretStr("")

    model_config = SettingsConfigDict(
        env_file=_env_file_path(),
        extra="ignore",
    )

    @property
    def postgres_dsn(self) -> str:
        """组装仅用于数据库连接的 DSN，不在日志中输出。"""
        user = quote_plus(self.postgres_user)
        password = quote_plus(self.postgres_password.get_secret_value())
        return f"postgresql://{user}:{password}@{self.postgres_host}:{self.postgres_port}/{self.postgres_db}"

    @property
    def normalized_core_api_base_url(self) -> str:
        """返回不带尾部斜杠的 Java 基础地址。"""
        return self.core_api_base_url.rstrip("/")
