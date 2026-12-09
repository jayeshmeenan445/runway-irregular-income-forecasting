from datetime import date, timedelta

from fastapi.testclient import TestClient

from runway_analytics.main import create_app


def _origin(as_of: date) -> dict:

    return {
        "forecastRequest": {
            "contractVersion": "1",
            "currencyCode": "INR",
            "asOfDate": as_of.isoformat(),
            "currentBalanceMinor": 100_000,
            "horizonDays": 30,
            "simulationRuns": 100,
            "seed": 5678,
            "incomeStreams": [],
            "recurringBills": [],
            "variableSpendingHistory": {
                "observedDays": 180,
                "expenses": [],
            },
            "holidayDates": [],
        },
        "actualBalances": [
            {
                "observedDate": (
                    as_of + timedelta(days=offset)
                ).isoformat(),
                "actualBalanceMinor": 100_000,
            }
            for offset in range(1, 31)
        ],
    }


def _payload() -> dict:

    return {
        "contractVersion": "1",
        "currencyCode": "INR",
        "origins": [
            _origin(date(2026, 1, 1)),
            _origin(date(2026, 2, 1)),
        ],
    }


def test_backtest_endpoint_requires_service_token(monkeypatch):

    monkeypatch.setenv(
        "RUNWAY_ANALYTICS_TOKEN",
        "test-only-token",
    )

    client = TestClient(create_app())

    response = client.post(
        "/api/v1/backtest",
        json=_payload(),
    )

    assert response.status_code == 401


def test_backtest_endpoint_returns_metrics(monkeypatch):

    monkeypatch.setenv(
        "RUNWAY_ANALYTICS_TOKEN",
        "test-only-token",
    )

    client = TestClient(create_app())

    response = client.post(
        "/api/v1/backtest",
        json=_payload(),
        headers={
            "Authorization": "Bearer test-only-token"
        },
    )

    assert response.status_code == 200

    body = response.json()

    assert body["serviceStatus"] == "SUCCESS"
    assert body["observations"] == 60
    assert len(body["origins"]) == 2

    assert "coveragePercent" in body
    assert "maeMinor" in body