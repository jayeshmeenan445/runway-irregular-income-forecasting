from __future__ import annotations

from datetime import date, timedelta
from decimal import Decimal, ROUND_HALF_UP
from typing import Annotated, Literal

import pycountry
from pydantic import Field, field_validator, model_validator

from .engine import generate_forecast
from .models import (
    CONTRACT_VERSION,
    MAX_MINOR,
    MIN_MINOR,
    ForecastRequest,
    StrictModel,
)

MAX_ABSOLUTE_ERROR_MINOR = (2**64) - 1


class BacktestObservation(StrictModel):
    observed_date: date = Field(alias="observedDate")

    actual_balance_minor: Annotated[
        int,
        Field(
            alias="actualBalanceMinor",
            ge=MIN_MINOR,
            le=MAX_MINOR,
            strict=True,
        ),
    ]


class BacktestOriginInput(StrictModel):
    forecast_request: ForecastRequest = Field(alias="forecastRequest")

    actual_balances: Annotated[
        list[BacktestObservation],
        Field(alias="actualBalances", min_length=30, max_length=90),
    ]

    @model_validator(mode="after")
    def validate_actual_dates(self) -> "BacktestOriginInput":
        request = self.forecast_request

        if len(self.actual_balances) != request.horizon_days:
            raise ValueError(
                "actualBalances must contain exactly horizonDays observations"
            )

        for offset, observation in enumerate(self.actual_balances, start=1):
            expected_date = request.as_of_date + timedelta(days=offset)

            if observation.observed_date != expected_date:
                raise ValueError(
                    "actualBalances dates must be consecutive "
                    "and start the day after asOfDate"
                )

        return self


class BacktestRequest(StrictModel):
    contract_version: str = Field(
        alias="contractVersion",
        min_length=1,
        max_length=20,
    )

    currency_code: str = Field(
        alias="currencyCode",
        min_length=3,
        max_length=3,
    )

    origins: Annotated[
        list[BacktestOriginInput],
        Field(min_length=2, max_length=12),
    ]

    @field_validator("contract_version")
    @classmethod
    def validate_contract_version(cls, value: str) -> str:
        if value != CONTRACT_VERSION:
            raise ValueError(
                f"Unsupported contractVersion; "
                f"supported version is {CONTRACT_VERSION}"
            )

        return value

    @field_validator("currency_code")
    @classmethod
    def validate_currency(cls, value: str) -> str:
        normalized = value.upper()

        if pycountry.currencies.get(alpha_3=normalized) is None:
            raise ValueError(
                "currencyCode must be a recognized ISO 4217 code"
            )

        return normalized

    @model_validator(mode="after")
    def validate_origins(self) -> "BacktestRequest":
        previous_date = None

        for origin in self.origins:
            request = origin.forecast_request

            if request.currency_code != self.currency_code:
                raise ValueError(
                    "Every forecastRequest currencyCode must match "
                    "the backtest currencyCode"
                )

            if request.simulation_runs > 1000:
                raise ValueError(
                    "Backtest forecast requests may use "
                    "at most 1000 simulation runs"
                )

            if (
                previous_date is not None
                and request.as_of_date <= previous_date
            ):
                raise ValueError(
                    "Backtest origins must be in strictly increasing date order"
                )

            previous_date = request.as_of_date

        return self


class BacktestOriginResult(StrictModel):
    origin_date: date = Field(alias="originDate")

    horizon_days: int = Field(
        alias="horizonDays",
        ge=30,
        le=90,
        strict=True,
    )

    observations: int = Field(
        ge=30,
        le=90,
        strict=True,
    )

    covered_observations: int = Field(
        alias="coveredObservations",
        ge=0,
        le=90,
        strict=True,
    )

    coverage_percent: float = Field(
        alias="coveragePercent",
        ge=0,
        le=100,
    )

    mae_minor: int = Field(
        alias="maeMinor",
        ge=0,
        le=MAX_ABSOLUTE_ERROR_MINOR,
        strict=True,
    )


class BacktestResponse(StrictModel):
    contract_version: str = Field(alias="contractVersion")

    currency_code: str = Field(alias="currencyCode")

    service_status: Literal["SUCCESS"] = Field(alias="serviceStatus")

    origins: Annotated[
        list[BacktestOriginResult],
        Field(min_length=2, max_length=12),
    ]

    observations: int = Field(
        ge=60,
        le=1080,
        strict=True,
    )

    covered_observations: int = Field(
        alias="coveredObservations",
        ge=0,
        le=1080,
        strict=True,
    )

    coverage_percent: float = Field(
        alias="coveragePercent",
        ge=0,
        le=100,
    )

    mae_minor: int = Field(
        alias="maeMinor",
        ge=0,
        le=MAX_ABSOLUTE_ERROR_MINOR,
        strict=True,
    )


def _rounded_mean_absolute_error(errors: list[int]) -> int:
    if not errors:
        raise ValueError("Cannot calculate MAE without observations")

    mean = Decimal(sum(errors)) / Decimal(len(errors))

    return int(
        mean.quantize(
            Decimal("1"),
            rounding=ROUND_HALF_UP,
        )
    )


def _coverage_percent(covered: int, total: int) -> float:
    if total <= 0:
        raise ValueError("Coverage requires at least one observation")

    percentage = (
        Decimal(covered) * Decimal("100")
    ) / Decimal(total)

    return float(
        percentage.quantize(
            Decimal("0.01"),
            rounding=ROUND_HALF_UP,
        )
    )


def run_backtest(request: BacktestRequest) -> BacktestResponse:
    """
    Evaluate forecasts at chronological origins.

    Actual balances are used only for scoring.
    They are never passed to generate_forecast().
    """

    origin_results: list[BacktestOriginResult] = []

    all_errors: list[int] = []

    total_observations = 0
    total_covered = 0

    for origin in request.origins:
        forecast_request = origin.forecast_request

        # Generate forecast using only the supplied historical inputs.
        forecast = generate_forecast(forecast_request)

        points_by_date = {
            point.forecast_date: point
            for point in forecast.points
        }

        errors: list[int] = []
        covered = 0

        # Actual outcomes are accessed only after forecast generation.
        for actual in origin.actual_balances:
            point = points_by_date.get(actual.observed_date)

            if point is None or point.day_offset == 0:
                raise ValueError(
                    "Forecast response is missing an expected evaluation date"
                )

            # P10-P90 interval coverage.
            if (
                point.p10_minor
                <= actual.actual_balance_minor
                <= point.p90_minor
            ):
                covered += 1

            # Absolute error between median forecast and actual balance.
            error = abs(
                point.p50_minor - actual.actual_balance_minor
            )

            errors.append(error)

        observation_count = len(errors)

        origin_results.append(
            BacktestOriginResult(
                originDate=forecast_request.as_of_date,
                horizonDays=forecast_request.horizon_days,
                observations=observation_count,
                coveredObservations=covered,
                coveragePercent=_coverage_percent(
                    covered,
                    observation_count,
                ),
                maeMinor=_rounded_mean_absolute_error(errors),
            )
        )

        all_errors.extend(errors)

        total_observations += observation_count
        total_covered += covered

    return BacktestResponse(
        contractVersion=CONTRACT_VERSION,
        currencyCode=request.currency_code,
        serviceStatus="SUCCESS",
        origins=origin_results,
        observations=total_observations,
        coveredObservations=total_covered,
        coveragePercent=_coverage_percent(
            total_covered,
            total_observations,
        ),
        maeMinor=_rounded_mean_absolute_error(all_errors),
    )