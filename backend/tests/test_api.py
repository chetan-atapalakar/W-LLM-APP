import asyncio
import json

import httpx
from fastapi.testclient import TestClient

from app.core.config import settings
from app.main import app
from app.providers import ModelConfig, list_provider_models, stream_chat


client = TestClient(app)


def test_health_is_public():
    response = client.get("/health")
    assert response.status_code == 200
    assert response.json()["status"] == "ok"


def test_wimble_model_identities_are_exposed_in_development():
    original = (
        settings.wimble_gateway_token,
        settings.app_env,
        settings.allow_unauthenticated_development,
    )
    settings.wimble_gateway_token = ""
    settings.app_env = "development"
    settings.allow_unauthenticated_development = True
    try:
        response = client.get("/v1/models")
        assert response.status_code == 200
        assert {item["label"] for item in response.json()["data"]} == {
            "W Synax", "W Clarix", "W Velocx", "W Code"
        }
    finally:
        (
            settings.wimble_gateway_token,
            settings.app_env,
            settings.allow_unauthenticated_development,
        ) = original


def test_gateway_rejects_missing_or_invalid_token():
    original = (
        settings.wimble_gateway_token,
        settings.app_env,
        settings.allow_unauthenticated_development,
    )
    settings.wimble_gateway_token = "test-gateway-token"
    settings.app_env = "development"
    settings.allow_unauthenticated_development = False
    try:
        assert client.get("/v1/models").status_code == 401
        assert client.get(
            "/v1/models",
            headers={"Authorization": "Bearer incorrect-token"},
        ).status_code == 401
        assert client.get(
            "/v1/models",
            headers={"Authorization": "Bearer test-gateway-token"},
        ).status_code == 200
    finally:
        (
            settings.wimble_gateway_token,
            settings.app_env,
            settings.allow_unauthenticated_development,
        ) = original


def test_production_refuses_to_run_without_gateway_token():
    original = (
        settings.wimble_gateway_token,
        settings.app_env,
        settings.allow_unauthenticated_development,
    )
    settings.wimble_gateway_token = ""
    settings.app_env = "production"
    settings.allow_unauthenticated_development = True
    try:
        assert client.get("/v1/models").status_code == 503
    finally:
        (
            settings.wimble_gateway_token,
            settings.app_env,
            settings.allow_unauthenticated_development,
        ) = original


def test_development_requires_explicit_unauthenticated_opt_in():
    original = (
        settings.wimble_gateway_token,
        settings.app_env,
        settings.allow_unauthenticated_development,
    )
    settings.wimble_gateway_token = ""
    settings.app_env = "development"
    settings.allow_unauthenticated_development = False
    try:
        assert client.get("/v1/models").status_code == 503
    finally:
        (
            settings.wimble_gateway_token,
            settings.app_env,
            settings.allow_unauthenticated_development,
        ) = original


def test_unconfigured_model_returns_clear_503():
    original = (
        settings.wimble_gateway_token,
        settings.app_env,
        settings.allow_unauthenticated_development,
    )
    settings.wimble_gateway_token = ""
    settings.app_env = "development"
    settings.allow_unauthenticated_development = True
    try:
        response = client.post(
            "/v1/chat/completions",
            json={"model": "W Synax", "messages": [{"role": "user", "content": "Hello"}]},
        )
        assert response.status_code == 503
    finally:
        (
            settings.wimble_gateway_token,
            settings.app_env,
            settings.allow_unauthenticated_development,
        ) = original


def test_chat_request_rejects_unknown_model_and_excessive_history():
    assert client.post(
        "/v1/chat/completions",
        json={"model": "Other", "messages": [{"role": "user", "content": "Hello"}]},
    ).status_code == 422
    assert client.post(
        "/v1/chat/completions",
        json={
            "model": "W Synax",
            "messages": [{"role": "user", "content": "Hello"}] * 101,
        },
    ).status_code == 422


def test_chat_request_rejects_oversized_message():
    response = client.post(
        "/v1/chat/completions",
        json={"model": "W Synax", "messages": [{"role": "user", "content": "x" * 50_001}]},
    )
    assert response.status_code == 422


def test_chat_stream_transforms_provider_chunks(monkeypatch):
    import app.main as main_module

    original = (
        settings.wimble_gateway_token,
        settings.app_env,
        settings.allow_unauthenticated_development,
        settings.w_synax_base_url,
        settings.w_synax_api_key,
        settings.w_synax_model,
    )
    settings.wimble_gateway_token = ""
    settings.app_env = "development"
    settings.allow_unauthenticated_development = True
    settings.w_synax_base_url = "https://provider.example/v1"
    settings.w_synax_api_key = "test-key"
    settings.w_synax_model = "provider-model"

    async def fake_stream_chat(config, messages, temperature=None):
        assert config.label == "W Synax"
        assert messages[-1]["content"] == "Test stream"
        yield json.dumps({"choices": [{"delta": {"content": "Hello"}}]})
        yield "[DONE]"

    monkeypatch.setattr(main_module, "stream_chat", fake_stream_chat)
    try:
        response = client.post(
            "/v1/chat/completions",
            json={"model": "W Synax", "messages": [{"role": "user", "content": "Test stream"}]},
        )
        assert response.status_code == 200
        assert '"type": "delta", "text": "Hello"' in response.text
        assert "data: [DONE]" in response.text
    finally:
        (
            settings.wimble_gateway_token,
            settings.app_env,
            settings.allow_unauthenticated_development,
            settings.w_synax_base_url,
            settings.w_synax_api_key,
            settings.w_synax_model,
        ) = original


def collect(async_iterator):
    async def _collect():
        return [item async for item in async_iterator]
    return asyncio.run(_collect())


def test_openai_adapter_uses_bearer_and_normalizes_stream():
    captured = {}

    async def handler(request: httpx.Request):
        captured["url"] = str(request.url)
        captured["authorization"] = request.headers.get("authorization")
        captured["payload"] = json.loads(request.content)
        return httpx.Response(
            200,
            text='data: {"choices":[{"delta":{"content":"OpenAI"}}]}\n\ndata: [DONE]\n\n',
            headers={"content-type": "text/event-stream"},
        )

    config = ModelConfig(
        label="W Synax",
        description="test",
        provider="openai_compatible",
        base_url="https://api.openai.com/v1",
        api_key="openai-test-secret",
        model="test-model",
    )
    chunks = collect(stream_chat(
        config,
        [{"role": "user", "content": "Hello"}],
        transport=httpx.MockTransport(handler),
    ))

    assert chunks[0].find('"OpenAI"') >= 0
    assert chunks[-1] == "[DONE]"
    assert captured["url"] == "https://api.openai.com/v1/chat/completions"
    assert captured["authorization"] == "Bearer openai-test-secret"
    assert captured["payload"]["model"] == "test-model"
    assert "temperature" not in captured["payload"]


def test_gemini_adapter_uses_official_openai_compatible_base_url():
    captured = {}

    async def handler(request: httpx.Request):
        captured["url"] = str(request.url)
        captured["authorization"] = request.headers.get("authorization")
        return httpx.Response(
            200,
            text='data: {"choices":[{"delta":{"content":"Gemini"}}]}\n\ndata: [DONE]\n\n',
            headers={"content-type": "text/event-stream"},
        )

    config = ModelConfig(
        label="W Velocx",
        description="test",
        provider="openai_compatible",
        base_url="https://generativelanguage.googleapis.com/v1beta/openai",
        api_key="gemini-test-secret",
        model="gemini-test-model",
    )
    chunks = collect(stream_chat(
        config,
        [{"role": "user", "content": "Hello"}],
        transport=httpx.MockTransport(handler),
    ))

    assert '"Gemini"' in chunks[0]
    assert chunks[-1] == "[DONE]"
    assert captured["url"] == "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"
    assert captured["authorization"] == "Bearer gemini-test-secret"


def test_anthropic_adapter_uses_native_messages_and_sse():
    captured = {}

    async def handler(request: httpx.Request):
        captured["url"] = str(request.url)
        captured["api_key"] = request.headers.get("x-api-key")
        captured["api_version"] = request.headers.get("anthropic-version")
        captured["payload"] = json.loads(request.content)
        return httpx.Response(
            200,
            text=(
                'event: message_start\n'
                'data: {"type":"message_start","message":{"id":"msg_test"}}\n\n'
                'event: content_block_delta\n'
                'data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"Claude"}}\n\n'
                'event: message_stop\n'
                'data: {"type":"message_stop"}\n\n'
            ),
            headers={"content-type": "text/event-stream"},
        )

    config = ModelConfig(
        label="W Clarix",
        description="test",
        provider="anthropic_messages",
        base_url="https://api.anthropic.com/v1",
        api_key="claude-test-secret",
        model="claude-test-model",
        api_version="2026-10-21",
        max_output_tokens=2048,
    )
    chunks = collect(stream_chat(
        config,
        [
            {"role": "system", "content": "Be clear."},
            {"role": "user", "content": "Hello"},
        ],
        transport=httpx.MockTransport(handler),
    ))

    assert '"Claude"' in chunks[0]
    assert chunks[-1] == "[DONE]"
    assert captured["url"] == "https://api.anthropic.com/v1/messages"
    assert captured["api_key"] == "claude-test-secret"
    assert captured["api_version"] == "2026-10-21"
    assert captured["payload"]["system"] == "Be clear."
    assert captured["payload"]["max_tokens"] == 2048
    assert captured["payload"]["messages"] == [{"role": "user", "content": "Hello"}]


def test_anthropic_stream_requires_message_stop():
    async def handler(request: httpx.Request):
        return httpx.Response(
            200,
            text='event: content_block_delta\ndata: {"type":"content_block_delta","delta":{"type":"text_delta","text":"Partial"}}\n\n',
            headers={"content-type": "text/event-stream"},
        )

    config = ModelConfig(
        label="W Clarix",
        description="test",
        provider="anthropic_messages",
        base_url="https://api.anthropic.com/v1",
        api_key="test-key",
        model="claude-test-model",
        api_version="2026-10-21",
    )
    try:
        collect(stream_chat(
            config,
            [{"role": "user", "content": "Hello"}],
            transport=httpx.MockTransport(handler),
        ))
        raise AssertionError("Expected incomplete Anthropic stream to fail")
    except RuntimeError as error:
        assert "message_stop" in str(error)


def test_model_catalogue_requires_credentials_but_not_selected_model():
    async def handler(request: httpx.Request):
        assert request.url.path == "/v1/models"
        assert request.headers["authorization"] == "Bearer catalogue-key"
        return httpx.Response(200, json={"data": [{"id": "model-a"}, {"id": "model-b"}]})

    config = ModelConfig(
        label="W Synax",
        description="test",
        provider="openai_compatible",
        base_url="https://api.openai.com/v1",
        api_key="catalogue-key",
        model="",
    )
    models = asyncio.run(list_provider_models(config, transport=httpx.MockTransport(handler)))
    assert models == ["model-a", "model-b"]


def test_anthropic_adapter_merges_adjacent_roles_and_extracts_system():
    from app.providers import _anthropic_messages

    system, conversation = _anthropic_messages([
        {"role": "system", "content": "Be concise."},
        {"role": "user", "content": "First part"},
        {"role": "user", "content": "Second part"},
        {"role": "assistant", "content": "Answer"},
        {"role": "assistant", "content": "Continued"},
        {"role": "user", "content": "Follow up"},
    ])

    assert system == "Be concise."
    assert conversation == [
        {"role": "user", "content": "First part\n\nSecond part"},
        {"role": "assistant", "content": "Answer\n\nContinued"},
        {"role": "user", "content": "Follow up"},
    ]


def test_anthropic_adapter_rejects_assistant_led_context():
    from app.providers import _anthropic_messages

    try:
        _anthropic_messages([
            {"role": "assistant", "content": "Earlier assistant response"},
            {"role": "user", "content": "Next question"},
        ])
        raise AssertionError("Expected assistant-led context to be rejected")
    except ValueError as error:
        assert "begin with a user message" in str(error)


def test_anthropic_model_catalogue_uses_documented_bearer_auth():
    async def handler(request: httpx.Request):
        assert request.url.path == "/v1/models"
        assert request.headers["authorization"] == "Bearer claude-catalogue-key"
        assert request.headers["anthropic-version"] == "2026-10-21"
        assert request.url.params["limit"] == "1000"
        assert request.url.params["lifecycle[]"] == "active"
        return httpx.Response(
            200,
            json={
                "data": [
                    {"id": "claude-model-new", "lifecycle": "active"},
                    {"id": "claude-model-retired", "lifecycle": "retired"},
                    {"id": "claude-model-old", "lifecycle": "deprecated"},
                    {"id": "claude-model-next", "lifecycle": "active"},
                ],
                "has_more": False,
            },
        )

    config = ModelConfig(
        label="W Clarix",
        description="test",
        provider="anthropic_messages",
        base_url="https://api.anthropic.com/v1",
        api_key="claude-catalogue-key",
        model="",
        api_version="2026-10-21",
    )
    models = asyncio.run(
        list_provider_models(config, transport=httpx.MockTransport(handler))
    )
    assert models == ["claude-model-new", "claude-model-next"]
