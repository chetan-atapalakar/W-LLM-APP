from fastapi.testclient import TestClient
from app.main import app

client = TestClient(app)

def test_health():
    response = client.get("/health")
    assert response.status_code == 200
    assert response.json()["status"] == "ok"

def test_wimble_model_identities_are_exposed():
    response = client.get("/v1/models")
    assert response.status_code == 200
    assert {item["label"] for item in response.json()["data"]} == {"W Synax", "W Clarix", "W Velocx", "W Code"}

def test_unconfigured_model_returns_clear_503():
    response = client.post("/v1/chat/completions", json={"model": "W Synax", "messages": [{"role": "user", "content": "Hello"}]})
    assert response.status_code == 503
