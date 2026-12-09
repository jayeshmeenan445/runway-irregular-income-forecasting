import pytest
from pydantic import ValidationError

from runway_analytics.models import ForecastRequest


def valid_request():
    return {
        "contractVersion": "1",
        "currencyCode": "INR",
        "asOfDate": "2026-12-06",
        "currentBalanceMinor": 500000,
        "horizonDays": 90,
        "simulationRuns": 2000,
        "seed": 123456,
        "incomeStreams": [
            {
                "meanAmountMinor": 10000,
                "cadenceDays": 30,
                "expectedNextDate": "2026-12-17",
                "coefficientVariation": 0.10,
                "meanLatenessDays": 0.0,
                "reliabilityScore": 85,
                "amountSamplesMinor": [12500, 9500],
            }
        ],
        "recurringBills": [],
        "variableSpendingHistory": {
            "observedDays": 30,
            "expenses": [],
        },
        "holidayDates": [],
        "weekendSpendingMultiplier": 1.10,
        "holidaySpendingMultiplier": 1.10,
    }


def test_accepts_java_income_sample_json_field():
    request = ForecastRequest.model_validate(valid_request())

    assert len(request.income_streams) == 1

    income = request.income_streams[0]

    assert income.amount_samples_minor == [12500, 9500]
    assert income.mean_amount_minor == 10000


def test_serializes_income_samples_using_java_field_name():
    request = ForecastRequest.model_validate(valid_request())

    serialized = request.model_dump(by_alias=True)

    assert serialized["incomeStreams"][0]["amountSamplesMinor"] == [
        12500,
        9500,
    ]


def test_rejects_non_integer_income_samples():
    payload = valid_request()
    payload["incomeStreams"][0]["amountSamplesMinor"] = [12500, 9500.5]

    with pytest.raises(ValidationError):
        ForecastRequest.model_validate(payload)


def test_rejects_more_than_120_income_samples():
    payload = valid_request()
    payload["incomeStreams"][0]["amountSamplesMinor"] = [
        10000
    ] * 121

    with pytest.raises(ValidationError):
        ForecastRequest.model_validate(payload)