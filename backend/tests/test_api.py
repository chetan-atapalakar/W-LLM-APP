from fastapi.testclient import TestClient

from app.core.config import settings
from app.main import app


client = TestClient(app)


def test_health_is_public():
    response = client.get("/health")
    assert response.status_code == 200
    assert response.json()["status"] == "ok"


def test_wimble_model_identities_are_exposed_in_development():
    original_token = settings.wimble_gateway_token
    original_environment = settings.app_env
    settings.wimble_gateway_token = ""
    settings.app_env = "development"
    try:
        response = client.get("/v1/models")
        assert response.status_code == 200
        assert {item["label"] for item in response.json()["data"]} == {
            "W Synax",
            "W Clarix",
            "W Velocx",
            "W Code",
        }
    finally:
        settings.wimble_gateway_token = original_token
        settings.app_env = original_environment


def test_gateway_rejects_missing_or_invalid_token():
    original_token = settings.wimble_gateway_token
    original_environment = settings.app_env
    settings.wimble_gateway_token = "test-gateway-token"
    settings.app_env = "development"
    try:
        assert client.get("/v1/models").status_code == 401
        assert client.get(
            "/v1/models",
            headers={"Authorization": "Bearer incorrect-token"},
        ).status_code == 401
        response = client.get(
            "/v1/models",
            headers={"Authorization": "Bearer test-gateway-token"},
        )
        assert response.status_code == 200
    finally:
        settings.wimble_gateway_token = original_token
        settings.app_env = original_environment


def test_production_refuses_to_run_without_gateway_token():
    original_token = settings.wimble_gateway_token
    original_environment = settings.app_env
    settings.wimble_gateway_token = ""
    settings.app_env = "production"
    try:
        response = client.get("/v1/models")
        assert response.status_code == 503
    finally:
        settings.wimble_gateway_token = original_token
        settings.app_env = original_environment


def test_unconfigured_model_returns_clear_503():
    original_token = settings.wimble_gateway_token
    original_environment = settings.app_env
    settings.wimble_gateway_token = ""
    settings.app_env = "development"
    try:
        response = client.post(
            "/v1/chat/completions",
            json={
                "model": "W Synax",
                "messages": [{"role": "user", "content": "Hello"}],
            },
        )
        assert response.status_code == 503
    finally:
        settings.wimble_gateway_token = original_token
        settings.app_env = original_environment


def test_chat_request_rejects_unknown_model_and_excessive_history():
    unknown_model = client.post(
        "/v1/chat/completions",
        json={"model": "Other", "messages": [{"role": "user", "content": "Hello"}]},
    )
    assert unknown_model.status_code == 422

    too_many_messages = client.post(
        "/v1/chat/completions",
        json={
            "model": "W Synax",
            "messages": [{"role": "user", "content": "Hello"}] * 101,
        },
    )
    assert too_many_messages.status_code == 422
