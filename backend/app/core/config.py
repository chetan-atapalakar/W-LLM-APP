from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    app_env: str = "development"
    wimble_gateway_token: str = ""
    allow_unauthenticated_development: bool = False

    # Provider base URLs have safe official defaults. Override only when using
    # an approved proxy or a different provider deployment.
    w_synax_base_url: str = "https://api.openai.com/v1"
    w_synax_api_key: str = ""
    w_synax_model: str = ""

    w_clarix_base_url: str = "https://api.anthropic.com/v1"
    w_clarix_api_key: str = ""
    w_clarix_model: str = ""
    w_clarix_api_version: str = "2026-10-21"
    w_clarix_max_output_tokens: int = 4096

    w_velocx_base_url: str = "https://generativelanguage.googleapis.com/v1beta/openai"
    w_velocx_api_key: str = ""
    w_velocx_model: str = ""

    # W Code stays deliberately unconfigured until the ERGO API contract is known.
    w_code_base_url: str = ""
    w_code_api_key: str = ""
    w_code_model: str = ""

    model_config = SettingsConfigDict(env_file=".env", extra="ignore")


settings = Settings()
