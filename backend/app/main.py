import hmac
import json

from fastapi import FastAPI, Header, HTTPException
from fastapi.responses import StreamingResponse

from .core.config import settings
from .models import ChatRequest
from .providers import configured, model_configs, stream_chat


app = FastAPI(title="Wimble AI Gateway", version="0.2.0")


def verify_gateway_access(authorization: str | None) -> None:
    expected_token = settings.wimble_gateway_token.strip()

    if not expected_token:
        if (
            settings.app_env.lower() in {"development", "dev"}
            and settings.allow_unauthenticated_development
        ):
            return
        raise HTTPException(
            status_code=503,
            detail="Gateway access is not configured. Set WIMBLE_GATEWAY_TOKEN on the server.",
        )

    scheme, _, supplied_token = (authorization or "").partition(" ")
    if (
        scheme.lower() != "bearer"
        or not supplied_token
        or not hmac.compare_digest(supplied_token.encode("utf-8"), expected_token.encode("utf-8"))
    ):
        raise HTTPException(status_code=401, detail="A valid Wimble gateway token is required.")


@app.get("/health")
async def health():
    return {"status": "ok", "service": "wimble-gateway"}


@app.get("/v1/models")
async def models(authorization: str | None = Header(default=None)):
    verify_gateway_access(authorization)
    return {
        "data": [
            {
                "id": key.lower().replace(" ", "-"),
                "label": key,
                "description": config.description,
                "available": configured(config),
            }
            for key, config in model_configs().items()
        ]
    }


@app.post("/v1/chat/completions")
async def chat(
    request: ChatRequest,
    authorization: str | None = Header(default=None),
):
    verify_gateway_access(authorization)

    config = model_configs()[request.model]
    if not configured(config):
        raise HTTPException(
            status_code=503,
            detail=f"{config.label} is not configured. Set its server-side base URL, key and model ID.",
        )

    async def events():
        try:
            async for data in stream_chat(
                config,
                [message.model_dump() for message in request.messages],
                request.temperature,
            ):
                if data == "[DONE]":
                    yield "data: [DONE]\n\n"
                    return

                try:
                    payload = json.loads(data)
                except json.JSONDecodeError:
                    continue

                choices = payload.get("choices")
                if not isinstance(choices, list) or not choices:
                    continue

                choice = choices[0]
                if not isinstance(choice, dict):
                    continue
                delta = choice.get("delta")
                if not isinstance(delta, dict):
                    continue
                content = delta.get("content")
                if isinstance(content, str) and content:
                    event = json.dumps({"type": "delta", "text": content})
                    yield f"data: {event}\n\n"

            yield "data: [DONE]\n\n"
        except Exception as exc:
            event = json.dumps({"type": "error", "message": str(exc)})
            yield f"data: {event}\n\n"

    return StreamingResponse(
        events(),
        media_type="text/event-stream",
        headers={
            "Cache-Control": "no-cache, no-transform",
            "X-Accel-Buffering": "no",
        },
    )
