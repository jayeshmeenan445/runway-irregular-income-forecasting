from datetime import date, timedelta

import pytest
from pydantic import ValidationError

from runway_analytics.models import ForecastResponse


def valid_response():
    start = date(2026, 12, 6)
    return {
        "contractVersion": "1",
        "currencyCode": "INR",
        "serviceStatus": "SUCCESS",
        "simulationRuns": 2000,
        "seed": 20261206,
        "assumptions": ["Test assumption"],
        "points": [
            {
                "dayOffset": offset,
                "forecastDate": start + timedelta(days=offset),
                "p10Minor": 1000,
                "p50Minor": 1100,
                "p90Minor": 1200,
            }
            for offset in range(31)
        ],
    }


def test_response_model_accepts_valid_versioned_response():
    response = ForecastResponse.model_validate(valid_response())
    assert response.contract_version == "1"
    assert len(response.points) == 31


def test_response_model_rejects_unsupported_version():
    payload = valid_response()
    payload["contractVersion"] = "2"
    with pytest.raises(ValidationError):
        ForecastResponse.model_validate(payload)


def test_response_model_rejects_non_consecutive_offsets():
    payload = valid_response()
    payload["points"][3]["dayOffset"] = 4
    with pytest.raises(ValidationError):
        ForecastResponse.model_validate(payload)


def test_response_model_rejects_non_consecutive_dates():
    payload = valid_response()
    payload["points"][3]["forecastDate"] = "2026-12-10"
    with pytest.raises(ValidationError):
        ForecastResponse.model_validate(payload)


def test_response_model_rejects_reversed_quantiles():
    payload = valid_response()
    payload["points"][3]["p10Minor"] = 1300
    with pytest.raises(ValidationError):
        ForecastResponse.model_validate(payload)


def test_response_model_rejects_invalid_currency():
    payload = valid_response()
    payload["currencyCode"] = "ZZZ"
    with pytest.raises(ValidationError):
        ForecastResponse.model_validate(payload)