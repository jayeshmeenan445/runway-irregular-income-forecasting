from fastapi.testclient import TestClient

from runway_analytics.main import create_app


def test_health_is_available_without_service_token(monkeypatch):
    monkeypatch.delenv("RUNWAY_ANALYTICS_TOKEN", raising=False)
    client = TestClient(create_app())

    response = client.get("/health")

    assert response.status_code == 200
    assert response.json() == {"status": "UP"}


def test_forecast_requires_service_token(monkeypatch, valid_payload):
    monkeypatch.setenv("RUNWAY_ANALYTICS_TOKEN", "test-secret")
    client = TestClient(create_app())

    response = client.post("/api/v1/forecast", json=valid_payload)

    assert response.status_code == 401


def test_forecast_rejects_wrong_token(monkeypatch, valid_payload):
    monkeypatch.setenv("RUNWAY_ANALYTICS_TOKEN", "test-secret")
    client = TestClient(create_app())

    response = client.post(
        "/api/v1/forecast",
        json=valid_payload,
        headers={"Authorization": "Bearer wrong-secret"},
    )

    assert response.status_code == 401


def test_forecast_returns_versioned_contract(monkeypatch, valid_payload):
    monkeypatch.setenv("RUNWAY_ANALYTICS_TOKEN", "test-secret")
    client = TestClient(create_app())

    response = client.post(
        "/api/v1/forecast",
        json=valid_payload,
        headers={"Authorization": "Bearer test-secret"},
    )

    assert response.status_code == 200
    body = response.json()
    assert body["contractVersion"] == "1"
    assert body["currencyCode"] == "INR"
    assert body["serviceStatus"] == "SUCCESS"
    assert len(body["points"]) == 31


def test_forecast_rejects_unsupported_contract(monkeypatch, valid_payload):
    monkeypatch.setenv("RUNWAY_ANALYTICS_TOKEN", "test-secret")
    valid_payload["contractVersion"] = "2"
    client = TestClient(create_app())

    response = client.post(
        "/api/v1/forecast",
        json=valid_payload,
        headers={"Authorization": "Bearer test-secret"},
    )

    assert response.status_code == 422


def test_forecast_rejects_invalid_currency(monkeypatch, valid_payload):
    monkeypatch.setenv("RUNWAY_ANALYTICS_TOKEN", "test-secret")
    valid_payload["currencyCode"] = "ZZZ"
    client = TestClient(create_app())

    response = client.post(
        "/api/v1/forecast",
        json=valid_payload,
        headers={"Authorization": "Bearer test-secret"},
    )

    assert response.status_code == 422


def test_forecast_rejects_non_integer_money(monkeypatch, valid_payload):
    monkeypatch.setenv("RUNWAY_ANALYTICS_TOKEN", "test-secret")
    valid_payload["currentBalanceMinor"] = 1250.50
    client = TestClient(create_app())

    response = client.post(
        "/api/v1/forecast",
        json=valid_payload,
        headers={"Authorization": "Bearer test-secret"},
    )

    assert response.status_code == 422


def test_forecast_rejects_unsupported_horizon(monkeypatch, valid_payload):
    monkeypatch.setenv("RUNWAY_ANALYTICS_TOKEN", "test-secret")
    valid_payload["horizonDays"] = 45
    client = TestClient(create_app())

    response = client.post(
        "/api/v1/forecast",
        json=valid_payload,
        headers={"Authorization": "Bearer test-secret"},
    )

    assert response.status_code == 422


def test_forecast_rejects_body_over_limit(monkeypatch, valid_payload):
    monkeypatch.setenv("RUNWAY_ANALYTICS_TOKEN", "test-secret")
    client = TestClient(create_app())
    response = client.post(
        "/api/v1/forecast",
        content=b" " * (1_048_577),
        headers={
            "Authorization": "Bearer test-secret",
            "Content-Type": "application/json",
        },
    )
    assert response.status_code == 413