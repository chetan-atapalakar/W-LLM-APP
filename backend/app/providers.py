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

def model_configs():
    return {
        "W Synax": ModelConfig("W Synax", "Reasoning and general assistance", settings.w_synax_base_url, settings.w_synax_api_key, settings.w_synax_model),
        "W Clarix": ModelConfig("W Clarix", "Writing and analysis", settings.w_clarix_base_url, settings.w_clarix_api_key, settings.w_clarix_model),
        "W Velocx": ModelConfig("W Velocx", "Fast multimodal model slot", settings.w_velocx_base_url, settings.w_velocx_api_key, settings.w_velocx_model),
        "W Code": ModelConfig("W Code", "Coding model slot (ERGO integration)", settings.w_code_base_url, settings.w_code_api_key, settings.w_code_model),
    }

def configured(c):
    return bool(c.base_url and c.api_key and c.model)

async def stream_chat(c, messages, temperature):
    if not configured(c):
        raise ValueError(f"{c.label} is not configured on the Wimble server.")
    url = c.base_url.rstrip("/") + "/chat/completions"
    headers = {"Authorization": f"Bearer {c.api_key}", "Content-Type": "application/json"}
    payload = {"model": c.model, "messages": messages, "temperature": temperature, "stream": True}
    async with httpx.AsyncClient(timeout=httpx.Timeout(90, connect=15)) as client:
        async with client.stream("POST", url, headers=headers, json=payload) as response:
            if response.is_error:
                body = (await response.aread()).decode("utf-8", errors="replace")
                raise RuntimeError(f"Provider HTTP {response.status_code}: {body[:400]}")
            async for line in response.aiter_lines():
                if line.startswith("data:"):
                    yield line[5:].strip()
