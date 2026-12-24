from dataclasses import dataclass
import json
from typing import AsyncIterator
from urllib.parse import urlsplit

import httpx

from .core.config import settings


@dataclass(frozen=True)
class ModelConfig:
    label: str
    description: str
    provider: str
    base_url: str
    api_key: str
    model: str
    api_version: str = ""
    max_output_tokens: int = 4096


def model_configs() -> dict[str, ModelConfig]:
    return {
        "W Synax": ModelConfig(
            label="W Synax",
            description="Reasoning and general assistance",
            provider="openai_compatible",
            base_url=settings.w_synax_base_url,
            api_key=settings.w_synax_api_key,
            model=settings.w_synax_model,
        ),
        "W Clarix": ModelConfig(
            label="W Clarix",
            description="Writing and analysis",
            provider="anthropic_messages",
            base_url=settings.w_clarix_base_url,
            api_key=settings.w_clarix_api_key,
            model=settings.w_clarix_model,
            api_version=settings.w_clarix_api_version,
            max_output_tokens=settings.w_clarix_max_output_tokens,
        ),
        "W Velocx": ModelConfig(
            label="W Velocx",
            description="Fast multimodal model slot",
            provider="openai_compatible",
            base_url=settings.w_velocx_base_url,
            api_key=settings.w_velocx_api_key,
            model=settings.w_velocx_model,
        ),
        "W Code": ModelConfig(
            label="W Code",
            description="Coding model slot (ERGO integration)",
            provider="openai_compatible",
            base_url=settings.w_code_base_url,
            api_key=settings.w_code_api_key,
            model=settings.w_code_model,
        ),
    }


def credentials_ready(config: ModelConfig) -> bool:
    return bool(config.api_key.strip() and _valid_base_url(config.base_url))


def configured(config: ModelConfig) -> bool:
    return credentials_ready(config) and bool(config.model.strip())


def _valid_base_url(value: str) -> bool:
    try:
        parsed = urlsplit(value.strip())
        return (
            parsed.scheme == "https"
            and bool(parsed.netloc)
            and not parsed.username
            and not parsed.password
            and not parsed.query
            and not parsed.fragment
        )
    except ValueError:
        return False


def _endpoint(base_url: str, path: str) -> str:
    return f"{base_url.rstrip('/')}/{path.lstrip('/')}"


def _provider_http_error(response: httpx.Response, provider_name: str) -> RuntimeError:
    request_id = (
        response.headers.get("request-id")
        or response.headers.get("anthropic-request-id")
        or response.headers.get("x-request-id")
    )
    suffix = f" Request ID: {request_id}." if request_id else ""
    return RuntimeError(
        f"{provider_name} returned HTTP {response.status_code}. "
        f"Check the API key, model ID, account access and billing.{suffix}"
    )


def _safe_provider_error(payload: dict) -> str:
    error = payload.get("error")
    if isinstance(error, dict):
        error_type = str(error.get("type") or error.get("code") or "provider_error")
        message = str(error.get("message") or "The provider rejected the request.")
        # Do not forward request headers, credentials or arbitrary provider payloads.
        return f"{error_type}: {message[:300]}"
    return "The provider returned an error while generating the response."


def _anthropic_messages(messages: list[dict]) -> tuple[str | None, list[dict]]:
    system_parts: list[str] = []
    conversation: list[dict] = []

    for message in messages:
        role = message.get("role")
        content = message.get("content", "")
        if not isinstance(content, str) or not content:
            continue
        if role == "system":
            system_parts.append(content)
        elif role in {"user", "assistant"}:
            if conversation and conversation[-1]["role"] == role:
                conversation[-1]["content"] += "\n\n" + content
            else:
                conversation.append({"role": role, "content": content})

    if not conversation or conversation[0]["role"] != "user":
        raise ValueError("A Claude conversation must begin with a user message.")

    system = "\n\n".join(system_parts) if system_parts else None
    return system, conversation

async def _stream_openai_compatible(
    config: ModelConfig,
    messages: list[dict],
    temperature: float | None,
    transport: httpx.AsyncBaseTransport | None = None,
) -> AsyncIterator[str]:
    url = _endpoint(config.base_url, "chat/completions")
    headers = {
        "Authorization": f"Bearer {config.api_key}",
        "Content-Type": "application/json",
        "Accept": "text/event-stream",
    }
    payload: dict = {
        "model": config.model,
        "messages": messages,
        "stream": True,
    }
    # Omit temperature by default: some reasoning model families reject it.
    if temperature is not None:
        payload["temperature"] = temperature

    timeout = httpx.Timeout(120.0, connect=15.0, write=30.0, pool=15.0)
    async with httpx.AsyncClient(
        timeout=timeout,
        follow_redirects=False,
        transport=transport,
    ) as client:
        async with client.stream("POST", url, headers=headers, json=payload) as response:
            if not response.is_success:
                raise _provider_http_error(response, config.label)

            completion_received = False
            async for line in response.aiter_lines():
                if not line.startswith("data:"):
                    continue

                data = line[5:].strip()
                if not data:
                    continue
                if data == "[DONE]":
                    completion_received = True
                    yield "[DONE]"
                    break

                try:
                    event = json.loads(data)
                except json.JSONDecodeError:
                    continue

                if isinstance(event, dict) and event.get("error"):
                    raise RuntimeError(_safe_provider_error(event))

                # The main gateway normalizes OpenAI-compatible delta objects.
                yield data

            if not completion_received:
                raise RuntimeError("The provider stream ended before its completion marker.")


async def _stream_anthropic(
    config: ModelConfig,
    messages: list[dict],
    temperature: float | None,
    transport: httpx.AsyncBaseTransport | None = None,
) -> AsyncIterator[str]:
    system, conversation = _anthropic_messages(messages)
    payload: dict = {
        "model": config.model,
        "max_tokens": config.max_output_tokens,
        "messages": conversation,
        "stream": True,
    }
    if system:
        payload["system"] = system
    if temperature is not None:
        payload["temperature"] = temperature

    headers = {
        "x-api-key": config.api_key,
        "anthropic-version": config.api_version,
        "Content-Type": "application/json",
        "Accept": "text/event-stream",
    }
    url = _endpoint(config.base_url, "messages")
    timeout = httpx.Timeout(120.0, connect=15.0, write=30.0, pool=15.0)

    async with httpx.AsyncClient(
        timeout=timeout,
        follow_redirects=False,
        transport=transport,
    ) as client:
        async with client.stream("POST", url, headers=headers, json=payload) as response:
            if not response.is_success:
                raise _provider_http_error(response, "W Clarix")

            completion_received = False
            async for line in response.aiter_lines():
                if not line.startswith("data:"):
                    continue

                data = line[5:].strip()
                if not data:
                    continue

                try:
                    event = json.loads(data)
                except json.JSONDecodeError:
                    continue

                if not isinstance(event, dict):
                    continue

                event_type = event.get("type")
                if event_type == "error":
                    raise RuntimeError(_safe_provider_error(event))

                if event_type == "content_block_delta":
                    delta = event.get("delta") or {}
                    if isinstance(delta, dict) and delta.get("type") == "text_delta":
                        text = delta.get("text")
                        if isinstance(text, str) and text:
                            normalized = json.dumps({
                                "choices": [{"delta": {"content": text}}]
                            })
                            yield normalized

                if event_type == "message_stop":
                    completion_received = True
                    yield "[DONE]"
                    break

            if not completion_received:
                raise RuntimeError("The Claude stream ended before message_stop.")


async def stream_chat(
    config: ModelConfig,
    messages: list[dict],
    temperature: float | None = None,
    transport: httpx.AsyncBaseTransport | None = None,
) -> AsyncIterator[str]:
    if not configured(config):
        raise ValueError(f"{config.label} is not configured on the Wimble server.")

    if config.provider == "anthropic_messages":
        async for chunk in _stream_anthropic(config, messages, temperature, transport):
            yield chunk
        return

    if config.provider == "openai_compatible":
        async for chunk in _stream_openai_compatible(config, messages, temperature, transport):
            yield chunk
        return

    raise ValueError(f"No adapter is registered for {config.provider}.")


async def list_provider_models(
    config: ModelConfig,
    transport: httpx.AsyncBaseTransport | None = None,
) -> list[str]:
    if not credentials_ready(config):
        raise ValueError(f"{config.label} API credentials are not configured.")

    if config.provider not in {"openai_compatible", "anthropic_messages"}:
        raise ValueError(f"No model catalogue adapter is registered for {config.provider}.")

    headers = {
        "Accept": "application/json",
    }
    params: dict[str, int] = {}
    if config.provider == "anthropic_messages":
        # The Anthropic Models API documents Bearer auth and accepts up to 1,000 rows.
        headers.update({
            "Authorization": f"Bearer {config.api_key}",
            "anthropic-version": config.api_version,
        })
        params["limit"] = 1000
        params["lifecycle[]"] = "active"
        provider_name = "W Clarix"
    else:
        headers["Authorization"] = f"Bearer {config.api_key}"
        provider_name = config.label

    url = _endpoint(config.base_url, "models")
    timeout = httpx.Timeout(30.0, connect=10.0, write=15.0, pool=10.0)
    async with httpx.AsyncClient(
        timeout=timeout,
        follow_redirects=False,
        transport=transport,
    ) as client:
        response = await client.get(url, headers=headers, params=params)
        if not response.is_success:
            raise _provider_http_error(response, provider_name)

        try:
            payload = response.json()
        except ValueError as exc:
            raise RuntimeError("The provider returned an invalid model catalogue.") from exc

    raw_items = payload.get("data")
    if not isinstance(raw_items, list):
        raw_items = payload.get("models")
    if not isinstance(raw_items, list):
        raise RuntimeError("The provider model catalogue had an unexpected format.")

    model_ids: list[str] = []
    seen_model_ids: set[str] = set()
    for item in raw_items:
        if not isinstance(item, dict):
            continue
        if config.provider == "anthropic_messages" and item.get("lifecycle") not in {None, "active"}:
            continue
        model_id = item.get("id") or item.get("name")
        if isinstance(model_id, str) and model_id.strip():
            # Gemini REST-style names may be returned as "models/<id>".
            normalized_id = model_id.removeprefix("models/").strip()
            if normalized_id and normalized_id not in seen_model_ids:
                model_ids.append(normalized_id)
                seen_model_ids.add(normalized_id)

    return model_ids[:500]
