from functools import lru_cache

from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    """AI 服务配置（支持 .env 与环境变量，变量名大小写不敏感）"""

    model_config = SettingsConfigDict(env_file=".env", extra="ignore")

    # OpenAI 兼容端点（OpenAI / DashScope compatible-mode / 自建 vLLM 均可）
    llm_base_url: str = "https://dashscope.aliyuncs.com/compatible-mode/v1"
    llm_api_key: str = ""
    chat_model: str = "qwen-plus"
    embed_model: str = "text-embedding-v3"


@lru_cache
def get_settings() -> Settings:
    return Settings()
