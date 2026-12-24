from pydantic_settings import BaseSettings, SettingsConfigDict

class Settings(BaseSettings):
    app_env: str = "development"
    wimble_gateway_token: str = ""
    allow_unauthenticated_development: bool = False
    w_synax_base_url: str = ""
    w_synax_api_key: str = ""
    w_synax_model: str = ""
    w_clarix_base_url: str = ""
    w_clarix_api_key: str = ""
    w_clarix_model: str = ""
    w_velocx_base_url: str = ""
    w_velocx_api_key: str = ""
    w_velocx_model: str = ""
    w_code_base_url: str = ""
    w_code_api_key: str = ""
    w_code_model: str = ""

    model_config = SettingsConfigDict(env_file=".env", extra="ignore")

settings = Settings()
