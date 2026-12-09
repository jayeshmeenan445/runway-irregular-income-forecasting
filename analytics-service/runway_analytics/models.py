from __future__ import annotations

from datetime import date
from typing import Annotated, Literal

import pycountry
from pydantic import BaseModel, ConfigDict, Field, field_validator, model_validator

CONTRACT_VERSION = "1"
MAX_MINOR = (2**63) - 1
MIN_MINOR = -(2**63)


class StrictModel(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True, populate_by_name=True)


class IncomeStreamInput(StrictModel):
    mean_amount_minor: Annotated[int, Field(alias="meanAmountMinor", gt=0, le=MAX_MINOR, strict=True)]
    cadence_days: Annotated[int, Field(alias="cadenceDays", ge=1, le=366, strict=True)]
    expected_next_date: date = Field(alias="expectedNextDate")
    coefficient_variation: Annotated[float, Field(alias="coefficientVariation", ge=0, le=3)] = 0.0
    mean_lateness_days: Annotated[float, Field(alias="meanLatenessDays", ge=0, le=60)] = 0.0
    reliability_score: Annotated[int, Field(alias="reliabilityScore", ge=0, le=100, strict=True)] = 100
    amount_samples_minor: Annotated[
        list[Annotated[int, Field(gt=0, le=MAX_MINOR, strict=True)]],
        Field(alias="amountSamplesMinor", max_length=120),
    ] = Field(default_factory=list)


class RecurringBillInput(StrictModel):
    mean_amount_minor: Annotated[int, Field(alias="meanAmountMinor", gt=0, le=MAX_MINOR, strict=True)]
    interval_days: Annotated[int, Field(alias="intervalDays", ge=1, le=366, strict=True)]
    next_due_date: date = Field(alias="nextDueDate")
    amount_tolerance_percent: Annotated[float, Field(alias="amountTolerancePercent", ge=0, le=100)] = 0.0


class ExpenseObservation(StrictModel):
    amount_minor: Annotated[int, Field(alias="amountMinor", gt=0, le=MAX_MINOR, strict=True)]
    weekday: Annotated[int, Field(ge=0, le=6, strict=True)]


class VariableSpendingHistory(StrictModel):
    observed_days: Annotated[int, Field(alias="observedDays", ge=1, le=730, strict=True)]
    expenses: Annotated[list[ExpenseObservation], Field(max_length=5000)] = Field(default_factory=list)


class ForecastRequest(StrictModel):
    contract_version: str = Field(alias="contractVersion", min_length=1, max_length=20)
    currency_code: str = Field(alias="currencyCode", min_length=3, max_length=3)
    as_of_date: date = Field(alias="asOfDate")
    current_balance_minor: Annotated[int, Field(ge=MIN_MINOR, le=MAX_MINOR, strict=True)] = Field(alias="currentBalanceMinor")
    horizon_days: Annotated[int, Field(alias="horizonDays", ge=1, le=90, strict=True)] = 90
    simulation_runs: Annotated[int, Field(alias="simulationRuns", ge=100, le=10000, strict=True)] = 2000
    seed: Annotated[int, Field(ge=0, le=(2**63) - 1, strict=True)] = 20261206
    income_streams: Annotated[list[IncomeStreamInput], Field(alias="incomeStreams", max_length=100)] = Field(default_factory=list)
    recurring_bills: Annotated[list[RecurringBillInput], Field(alias="recurringBills", max_length=200)] = Field(default_factory=list)
    variable_spending_history: VariableSpendingHistory = Field(alias="variableSpendingHistory")
    holiday_dates: Annotated[list[date], Field(alias="holidayDates", max_length=100)] = Field(default_factory=list)
    weekend_spending_multiplier: Annotated[float, Field(alias="weekendSpendingMultiplier", ge=0.5, le=3.0)] = 1.10
    holiday_spending_multiplier: Annotated[float, Field(alias="holidaySpendingMultiplier", ge=0.5, le=3.0)] = 1.10

    @field_validator("currency_code")
    @classmethod
    def validate_currency(cls, value: str) -> str:
        normalized = value.upper()
        if pycountry.currencies.get(alpha_3=normalized) is None:
            raise ValueError("currencyCode must be a recognized ISO 4217 code")
        return normalized

    @field_validator("contract_version")
    @classmethod
    def validate_contract_version(cls, value: str) -> str:
        if value != CONTRACT_VERSION:
            raise ValueError(f"Unsupported contractVersion; supported version is {CONTRACT_VERSION}")
        return value

    @model_validator(mode="after")
    def validate_dates(self) -> "ForecastRequest":
        if self.horizon_days not in (30, 60, 90):
            raise ValueError("horizonDays must be 30, 60, or 90")
        if any(item.expected_next_date < self.as_of_date for item in self.income_streams):
            raise ValueError("Income expectedNextDate cannot be before asOfDate")
        if any(item.next_due_date < self.as_of_date for item in self.recurring_bills):
            raise ValueError("Bill nextDueDate cannot be before asOfDate")
        return self


class ForecastPoint(StrictModel):
    day_offset: int = Field(alias="dayOffset", ge=0, le=90, strict=True)
    forecast_date: date = Field(alias="forecastDate")
    p10_minor: int = Field(alias="p10Minor", ge=MIN_MINOR, le=MAX_MINOR, strict=True)
    p50_minor: int = Field(alias="p50Minor", ge=MIN_MINOR, le=MAX_MINOR, strict=True)
    p90_minor: int = Field(alias="p90Minor", ge=MIN_MINOR, le=MAX_MINOR, strict=True)

    @model_validator(mode="after")
    def validate_quantile_order(self) -> "ForecastPoint":
        if not self.p10_minor <= self.p50_minor <= self.p90_minor:
            raise ValueError("Forecast quantiles must satisfy P10 <= P50 <= P90")
        return self


class ForecastResponse(StrictModel):
    contract_version: str = Field(alias="contractVersion", min_length=1, max_length=20)
    currency_code: str = Field(alias="currencyCode", min_length=3, max_length=3)
    service_status: Literal["SUCCESS"] = Field(alias="serviceStatus")
    simulation_runs: int = Field(alias="simulationRuns", ge=100, le=10000, strict=True)
    seed: int = Field(ge=0, le=(2**63) - 1, strict=True)
    assumptions: list[Annotated[str, Field(min_length=1, max_length=500)]] = Field(max_length=30)
    points: Annotated[list[ForecastPoint], Field(min_length=2, max_length=91)]

    @field_validator("contract_version")
    @classmethod
    def validate_response_version(cls, value: str) -> str:
        if value != CONTRACT_VERSION:
            raise ValueError(f"Unsupported response contractVersion; expected {CONTRACT_VERSION}")
        return value

    @field_validator("currency_code")
    @classmethod
    def validate_response_currency(cls, value: str) -> str:
        normalized = value.upper()
        if pycountry.currencies.get(alpha_3=normalized) is None:
            raise ValueError("Response currencyCode must be a recognized ISO 4217 code")
        return normalized

    @model_validator(mode="after")
    def validate_response_points(self) -> "ForecastResponse":
        first_date = self.points[0].forecast_date
        if self.points[0].day_offset != 0:
            raise ValueError("Response points must begin at dayOffset 0")
        for expected_offset, point in enumerate(self.points):
            if point.day_offset != expected_offset:
                raise ValueError("Response dayOffset values must be sequential")
            if point.forecast_date != first_date.fromordinal(first_date.toordinal() + expected_offset):
                raise ValueError("Response forecastDate values must be consecutive")
            if not point.p10_minor <= point.p50_minor <= point.p90_minor:
                raise ValueError("Response quantiles must satisfy P10 <= P50 <= P90")
        return self