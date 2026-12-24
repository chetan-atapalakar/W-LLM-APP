import json
from fastapi import FastAPI, HTTPException
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import StreamingResponse
from .models import ChatRequest
from .providers import model_configs, configured, stream_chat

app = FastAPI(title="Wimble AI Gateway", version="0.1.0")
app.add_middleware(CORSMiddleware, allow_origins=["*"], allow_methods=["GET", "POST"], allow_headers=["*"])

@app.get("/health")
async def health():
    return {"status": "ok", "service": "wimble-gateway"}

@app.get("/v1/models")
async def models():
    return {"data": [{"id": key.lower().replace(" ", "-"), "label": key, "description": c.description, "available": configured(c)} for key, c in model_configs().items()]}

@app.post("/v1/chat/completions")
async def chat(request: ChatRequest):
    c = model_configs()[request.model]
    if not configured(c):
        raise HTTPException(status_code=503, detail=f"{c.label} is not configured. Set its server-side base URL, key and model ID.")
    async def events():
        try:
            async for data in stream_chat(c, [m.model_dump() for m in request.messages], request.temperature):
                if data == "[DONE]":
                    yield "data: [DONE]\n\n"
                    return
                try:
                    parsed = json.loads(data)
                    text = parsed.get("choices", [{}])[0].get("delta", {}).get("content")
                    if text:
                        yield "data: " + json.dumps({"type": "delta", "text": text}) + "\n\n"
                except (json.JSONDecodeError, AttributeError, IndexError):
                    continue
            yield "data: [DONE]\n\n"
        except Exception as exc:
            yield "data: " + json.dumps({"type": "error", "message": str(exc)}) + "\n\n"
    return StreamingResponse(events(), media_type="text/event-stream", headers={"Cache-Control":"no-cache", "X-Accel-Buffering":"no"})
