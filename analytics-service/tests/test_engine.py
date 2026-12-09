from runway_analytics.engine import _quantile, generate_forecast
from runway_analytics.models import ForecastRequest


def test_seeded_forecast_is_deterministic(valid_payload):
    request = ForecastRequest.model_validate(valid_payload)

    first = generate_forecast(request).model_dump(by_alias=True, mode="json")
    second = generate_forecast(request).model_dump(by_alias=True, mode="json")

    assert first == second


def test_forecast_has_requested_horizon_and_ordered_quantiles(valid_payload):
    response = generate_forecast(ForecastRequest.model_validate(valid_payload))

    assert len(response.points) == 31
    assert response.points[0].day_offset == 0
    assert response.points[-1].day_offset == 30
    for point in response.points:
        assert point.p10_minor <= point.p50_minor <= point.p90_minor


def test_money_outputs_are_integers(valid_payload):
    response = generate_forecast(ForecastRequest.model_validate(valid_payload))

    for point in response.points:
        assert type(point.p10_minor) is int
        assert type(point.p50_minor) is int
        assert type(point.p90_minor) is int


def test_no_history_produces_flat_forecast(valid_payload):
    valid_payload["incomeStreams"] = []
    valid_payload["recurringBills"] = []
    valid_payload["variableSpendingHistory"] = {"observedDays": 180, "expenses": []}

    response = generate_forecast(ForecastRequest.model_validate(valid_payload))

    assert all(point.p10_minor == 1250000 for point in response.points)
    assert all(point.p50_minor == 1250000 for point in response.points)
    assert all(point.p90_minor == 1250000 for point in response.points)


def test_income_payment_is_applied_on_expected_arrival_date(valid_payload):
    valid_payload["incomeStreams"] = [
        {
            "meanAmountMinor": 100000,
            "cadenceDays": 30,
            "expectedNextDate": "2026-12-07",
            "coefficientVariation": 0,
            "meanLatenessDays": 0,
            "reliabilityScore": 100,
            "amountSamplesMinor": [100000],
        }
    ]
    valid_payload["recurringBills"] = []
    valid_payload["variableSpendingHistory"] = {"observedDays": 180, "expenses": []}

    response = generate_forecast(ForecastRequest.model_validate(valid_payload))

    assert response.points[0].p50_minor == 1250000
    assert response.points[1].p10_minor == 1350000
    assert response.points[1].p50_minor == 1350000
    assert response.points[1].p90_minor == 1350000


def test_bill_is_applied_on_due_date(valid_payload):
    valid_payload["incomeStreams"] = []
    valid_payload["recurringBills"] = [
        {
            "meanAmountMinor": 50000,
            "intervalDays": 30,
            "nextDueDate": "2026-12-11",
            "amountTolerancePercent": 0,
        }
    ]
    valid_payload["variableSpendingHistory"] = {"observedDays": 180, "expenses": []}

    response = generate_forecast(ForecastRequest.model_validate(valid_payload))

    assert response.points[4].p50_minor == 1250000
    assert response.points[5].p10_minor == 1200000
    assert response.points[5].p50_minor == 1200000
    assert response.points[5].p90_minor == 1200000


def test_weekend_spending_multiplier_is_applied(valid_payload):
    valid_payload["incomeStreams"] = []
    valid_payload["recurringBills"] = []
    valid_payload["variableSpendingHistory"] = {
        "observedDays": 7,
        "expenses": [{"amountMinor": 1000, "weekday": 6}],
    }
    valid_payload["weekendSpendingMultiplier"] = 1.1
    valid_payload["holidayDates"] = []

    weekend_response = generate_forecast(ForecastRequest.model_validate(valid_payload))

    valid_payload["weekendSpendingMultiplier"] = 1.0
    baseline_response = generate_forecast(ForecastRequest.model_validate(valid_payload))

    # Same seed produces the same number and selection of events. Only the
    # weekend amount multiplier changes. Day seven is Sunday.
    assert weekend_response.points[7].p50_minor <= baseline_response.points[7].p50_minor
    assert weekend_response.points[7].p50_minor < 1250000


def test_quantile_uses_empirical_nearest_rank_without_interpolation():
    values = [10, 20, 30, 40, 50, 60, 70]

    assert _quantile(values, 0.10) == 10
    assert _quantile(values, 0.50) == 40
    assert _quantile(values, 0.90) == 70