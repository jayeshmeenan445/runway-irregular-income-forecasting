from copy import deepcopy
from datetime import date, timedelta

import pytest
from pydantic import ValidationError

import runway_analytics.backtesting as backtesting

from runway_analytics.models import (
    ForecastPoint,
    ForecastResponse,
)


def _origin_payload(as_of: date) -> dict:

    actuals = [
        {
            "observedDate": (
                as_of + timedelta(days=offset)
            ).isoformat(),
            "actualBalanceMinor": 100_000,
        }
        for offset in range(1, 31)
    ]

    return {
        "forecastRequest": {
            "contractVersion": "1",
            "currencyCode": "INR",
            "asOfDate": as_of.isoformat(),
            "currentBalanceMinor": 100_000,
            "horizonDays": 30,
            "simulationRuns": 100,
            "seed": 1234,
            "incomeStreams": [],
            "recurringBills": [],
            "variableSpendingHistory": {
                "observedDays": 180,
                "expenses": [],
            },
            "holidayDates": [],
        },
        "actualBalances": actuals,
    }


@pytest.fixture
def valid_backtest_payload() -> dict:

    return {
        "contractVersion": "1",
        "currencyCode": "INR",
        "origins": [
            _origin_payload(date(2026, 1, 1)),
            _origin_payload(date(2026, 2, 1)),
        ],
    }


def _fixed_forecast(request):

    points = [
        ForecastPoint(
            dayOffset=offset,
            forecastDate=(
                request.as_of_date + timedelta(days=offset)
            ),
            p10Minor=90_000,
            p50Minor=100_000,
            p90Minor=110_000,
        )
        for offset in range(request.horizon_days + 1)
    ]

    return ForecastResponse(
        contractVersion="1",
        currencyCode=request.currency_code,
        serviceStatus="SUCCESS",
        simulationRuns=request.simulation_runs,
        seed=request.seed,
        assumptions=["synthetic test forecast"],
        points=points,
    )


def test_backtest_metrics_are_calculated_in_minor_units(
    monkeypatch,
    valid_backtest_payload,
):

    monkeypatch.setattr(
        backtesting,
        "generate_forecast",
        _fixed_forecast,
    )

    request = backtesting.BacktestRequest.model_validate(
        valid_backtest_payload
    )

    result = backtesting.run_backtest(request)

    assert result.observations == 60
    assert result.covered_observations == 60
    assert result.coverage_percent == 100.0
    assert result.mae_minor == 0
    assert len(result.origins) == 2


def test_actual_outcomes_are_not_passed_into_forecast(
    monkeypatch,
    valid_backtest_payload,
):

    captured_requests = []

    def capture_forecast(forecast_request):

        captured_requests.append(
            forecast_request.model_dump(
                by_alias=True,
                mode="json",
            )
        )

        return _fixed_forecast(forecast_request)

    monkeypatch.setattr(
        backtesting,
        "generate_forecast",
        capture_forecast,
    )

    first_payload = deepcopy(valid_backtest_payload)

    first = backtesting.BacktestRequest.model_validate(
        first_payload
    )

    backtesting.run_backtest(first)

    captured_first = deepcopy(captured_requests)

    captured_requests.clear()

    changed_payload = deepcopy(valid_backtest_payload)

    for origin in changed_payload["origins"]:
        for actual in origin["actualBalances"]:
            actual["actualBalanceMinor"] += 50_000

    changed = backtesting.BacktestRequest.model_validate(
        changed_payload
    )

    backtesting.run_backtest(changed)

    assert captured_requests == captured_first


def test_backtest_rejects_non_consecutive_actual_dates(
    valid_backtest_payload,
):

    valid_backtest_payload["origins"][0][
        "actualBalances"
    ][4]["observedDate"] = "2026-01-20"

    with pytest.raises(ValidationError):
        backtesting.BacktestRequest.model_validate(
            valid_backtest_payload
        )


def test_backtest_rejects_out_of_order_origins(
    valid_backtest_payload,
):

    valid_backtest_payload["origins"].reverse()

    with pytest.raises(ValidationError):
        backtesting.BacktestRequest.model_validate(
            valid_backtest_payload
        )


def test_backtest_rejects_more_than_1000_simulations(
    valid_backtest_payload,
):

    valid_backtest_payload["origins"][0][
        "forecastRequest"
    ]["simulationRuns"] = 1001

    with pytest.raises(ValidationError):
        backtesting.BacktestRequest.model_validate(
            valid_backtest_payload
        )


def test_backtest_uses_weighted_overall_metrics(
    monkeypatch,
    valid_backtest_payload,
):

    monkeypatch.setattr(
        backtesting,
        "generate_forecast",
        _fixed_forecast,
    )

    # First origin: all actual balances are inside P10-P90.
    # Second origin: all actual balances are above P90.

    for actual in valid_backtest_payload["origins"][1][
        "actualBalances"
    ]:
        actual["actualBalanceMinor"] = 120_000

    request = backtesting.BacktestRequest.model_validate(
        valid_backtest_payload
    )

    result = backtesting.run_backtest(request)

    assert result.origins[0].coverage_percent == 100.0
    assert result.origins[1].coverage_percent == 0.0

    assert result.coverage_percent == 50.0
    assert result.mae_minor == 10_000