from dataclasses import dataclass

import httpx

from .core.config import settings


@dataclass(frozen=True)
class ModelConfig:
    label: str
    description: str
    base_url: str
    api_key: str
    model: str


def model_configs() -> dict[str, ModelConfig]:
    return {
        "W Synax": ModelConfig(
            "W Synax",
            "Reasoning and general assistance",
            settings.w_synax_base_url,
            settings.w_synax_api_key,
            settings.w_synax_model,
        ),
        "W Clarix": ModelConfig(
            "W Clarix",
            "Writing and analysis",
            settings.w_clarix_base_url,
            settings.w_clarix_api_key,
            settings.w_clarix_model,
        ),
        "W Velocx": ModelConfig(
            "W Velocx",
            "Fast multimodal model slot",
            settings.w_velocx_base_url,
            settings.w_velocx_api_key,
            settings.w_velocx_model,
        ),
        "W Code": ModelConfig(
            "W Code",
            "Coding model slot (ERGO integration)",
            settings.w_code_base_url,
            settings.w_code_api_key,
            settings.w_code_model,
        ),
    }


def configured(config: ModelConfig) -> bool:
    return all(
        value.strip()
        for value in (config.base_url, config.api_key, config.model)
    )


async def stream_chat(config: ModelConfig, messages: list[dict], temperature: float):
    if not configured(config):
        raise ValueError(f"{config.label} is not configured on the Wimble server.")

    base_url = config.base_url.rstrip("/")
    url = f"{base_url}/chat/completions"
    headers = {
        "Authorization": f"Bearer {config.api_key}",
        "Content-Type": "application/json",
        "Accept": "text/event-stream",
    }
    payload = {
        "model": config.model,
        "messages": messages,
        "temperature": temperature,
        "stream": True,
    }

    timeout = httpx.Timeout(120.0, connect=15.0, write=30.0, pool=15.0)
    async with httpx.AsyncClient(timeout=timeout, follow_redirects=False) as client:
        async with client.stream("POST", url, headers=headers, json=payload) as response:
            if not response.is_success:
                # Do not echo arbitrary provider response bodies into the mobile client.
                raise RuntimeError(f"Provider returned HTTP {response.status_code}. Check server-side API configuration.")

            async for line in response.aiter_lines():
                if line.startswith("data:"):
                    yield line[5:].strip()
