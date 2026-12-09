
from copy import deepcopy

from fastapi.testclient import TestClient

from runway_analytics.main import create_app
from runway_analytics.scenarios import ScenarioRequest, run_scenario


def test_removing_income_changes_scenario_forecast(valid_payload):
    payload = {
        "forecastRequest": deepcopy(valid_payload),
        "incomeStreamIndex": 0,
        "removeIncome": True,
    }

    result = run_scenario(ScenarioRequest.model_validate(payload))

    assert result.service_status == "SUCCESS"
    assert result.baseline_forecast.points[0].p50_minor == (
        result.scenario_forecast.points[0].p50_minor
    )
    assert (
        result.baseline_forecast.points[-1].p50_minor
        != result.scenario_forecast.points[-1].p50_minor
    )


def test_one_off_income_is_applied_once(valid_payload):
    payload = {
        "forecastRequest": deepcopy(valid_payload),
        "oneOffAmountMinor": 250000,
        "oneOffDate": "2026-12-10",
    }

    result = run_scenario(ScenarioRequest.model_validate(payload))

    assert result.scenario_forecast.points[4].p50_minor > (
        result.baseline_forecast.points[4].p50_minor
    )


def test_one_off_expense_is_applied_once(valid_payload):
    payload = {
        "forecastRequest": deepcopy(valid_payload),
        "oneOffAmountMinor": -125000,
        "oneOffDate": "2026-12-10",
    }

    result = run_scenario(ScenarioRequest.model_validate(payload))

    assert result.scenario_forecast.points[4].p50_minor < (
        result.baseline_forecast.points[4].p50_minor
    )


def test_changing_bill_amount_changes_scenario(valid_payload):
    payload = {
        "forecastRequest": deepcopy(valid_payload),
        "recurringBillIndex": 0,
        "changedBillAmountMinor": 2500000,
    }

    result = run_scenario(ScenarioRequest.model_validate(payload))

    assert result.scenario_forecast.points[-1].p50_minor < (
        result.baseline_forecast.points[-1].p50_minor
    )


def test_delay_income_changes_expected_arrival(valid_payload):
    payload = {
        "forecastRequest": deepcopy(valid_payload),
        "incomeStreamIndex": 0,
        "delayDays": 14,
    }

    result = run_scenario(ScenarioRequest.model_validate(payload))

    assert result.scenario_forecast.points[0].p50_minor == (
        result.baseline_forecast.points[0].p50_minor
    )


def test_scenario_rejects_missing_one_off_date(valid_payload):
    payload = {
        "forecastRequest": deepcopy(valid_payload),
        "oneOffAmountMinor": 100000,
    }

    try:
        ScenarioRequest.model_validate(payload)
        assert False, "Expected scenario validation to fail."
    except ValueError:
        pass


def test_scenario_rejects_nonexistent_income_index(valid_payload):
    payload = {
        "forecastRequest": deepcopy(valid_payload),
        "incomeStreamIndex": 99,
        "removeIncome": True,
    }

    request = ScenarioRequest.model_validate(payload)

    try:
        run_scenario(request)
        assert False, "Expected invalid income index to fail."
    except ValueError as exception:
        assert "does not exist" in str(exception)


def test_scenario_endpoint_requires_service_token(monkeypatch, valid_payload):
    monkeypatch.setenv("RUNWAY_ANALYTICS_TOKEN", "test-secret")
    client = TestClient(create_app())

    response = client.post(
        "/api/v1/scenario",
        json={
            "forecastRequest": valid_payload,
            "incomeStreamIndex": 0,
            "removeIncome": True,
        },
    )

    assert response.status_code == 401


def test_scenario_endpoint_returns_both_forecasts(
    monkeypatch,
    valid_payload,
):
    monkeypatch.setenv("RUNWAY_ANALYTICS_TOKEN", "test-secret")
    client = TestClient(create_app())

    response = client.post(
        "/api/v1/scenario",
        json={
            "forecastRequest": valid_payload,
            "incomeStreamIndex": 0,
            "removeIncome": True,
        },
        headers={"Authorization": "Bearer test-secret"},
    )

    assert response.status_code == 200
    body = response.json()

    assert body["contractVersion"] == "1"
    assert body["serviceStatus"] == "SUCCESS"
    assert "baselineForecast" in body
    assert "scenarioForecast" in body
    assert len(body["baselineForecast"]["points"]) == 31
    assert len(body["scenarioForecast"]["points"]) == 31


def test_scenario_endpoint_rejects_oversized_body(
    monkeypatch,
    valid_payload,
):
    monkeypatch.setenv("RUNWAY_ANALYTICS_TOKEN", "test-secret")
    client = TestClient(create_app())

    response = client.post(
        "/api/v1/scenario",
        content=b" " * 1_048_577,
        headers={
            "Authorization": "Bearer test-secret",
            "Content-Type": "application/json",
        },
    )

    assert response.status_code == 413
