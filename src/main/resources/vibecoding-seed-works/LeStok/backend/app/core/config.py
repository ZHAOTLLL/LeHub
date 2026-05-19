from functools import lru_cache
from pathlib import Path
from typing import List

from pydantic import AliasChoices, Field
from pydantic_settings import BaseSettings, SettingsConfigDict


ENV_FILE = Path(__file__).resolve().parents[2] / ".env"


class Settings(BaseSettings):
    app_name: str = "LeStok Stock Copilot"
    app_env: str = "development"
    api_prefix: str = "/api/v1"
    backend_cors_origins: List[str] = Field(
        default_factory=lambda: [
            "http://localhost:5173",
            "http://127.0.0.1:5173",
            "http://localhost:8080",
            "http://127.0.0.1:8080",
            "http://localhost:18011",
            "http://127.0.0.1:18011",
        ]
    )
    database_url: str = "sqlite:///./app.db"
    demo_mode: bool = True

    llm_provider: str = "demo"
    llm_model: str = "gpt-4o-mini"
    openai_api_key: str | None = None
    openai_base_url: str | None = None
    ark_api_key: str | None = Field(default=None, validation_alias=AliasChoices("ARK_API_KEY", "VOLCENGINE_API_KEY"))
    ark_model: str = Field(
        default="doubao-seed-2-0-pro-260215",
        validation_alias=AliasChoices("ARK_MODEL", "ARK_MODEL_ID", "ARK_DEFAULT_MODEL"),
    )

    embedding_provider: str = "demo"
    vector_store_provider: str = "filesystem"
    market_data_provider: str = "akshare"
    news_data_provider: str = "akshare"

    postgres_host: str = "postgres"
    postgres_port: int = 5432
    postgres_db: str = "lestok"
    postgres_user: str = "lestok"
    postgres_password: str = "lestok"

    model_config = SettingsConfigDict(
        env_file=str(ENV_FILE),
        env_file_encoding="utf-8",
        case_sensitive=False,
        extra="ignore",
    )


@lru_cache
def get_settings() -> Settings:
    return Settings()
