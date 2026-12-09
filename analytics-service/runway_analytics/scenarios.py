
from __future__ import annotations

from datetime import date, timedelta

from pydantic import Field, model_validator

from .engine import generate_forecast
from .models import (
    MAX_MINOR,
    MIN_MINOR,
    ForecastRequest,
    ForecastResponse,
    IncomeStreamInput,
    RecurringBillInput,
    StrictModel,
)


class ScenarioRequest(StrictModel):
    forecast_request: ForecastRequest = Field(alias="forecastRequest")

    income_stream_index: int | None = Field(
        default=None,
        alias="incomeStreamIndex",
        ge=0,
        le=99,
        strict=True,
    )
    delay_days: int = Field(
        default=0,
        alias="delayDays",
        ge=0,
        le=365,
        strict=True,
    )
    remove_income: bool = Field(
        default=False,
        alias="removeIncome",
    )

    one_off_amount_minor: int | None = Field(
        default=None,
        alias="oneOffAmountMinor",
        ge=MIN_MINOR,
        le=MAX_MINOR,
        strict=True,
    )
    one_off_date: date | None = Field(
        default=None,
        alias="oneOffDate",
    )

    recurring_bill_index: int | None = Field(
        default=None,
        alias="recurringBillIndex",
        ge=0,
        le=199,
        strict=True,
    )
    changed_bill_amount_minor: int | None = Field(
        default=None,
        alias="changedBillAmountMinor",
        gt=0,
        le=MAX_MINOR,
        strict=True,
    )

    @model_validator(mode="after")
    def validate_scenario(self) -> "ScenarioRequest":
        has_income_index = self.income_stream_index is not None
        has_income_action = self.delay_days > 0 or self.remove_income

        if has_income_index != has_income_action:
            raise ValueError(
                "Select an income stream and either delay or remove it."
            )

        if self.remove_income and self.delay_days > 0:
            raise ValueError(
                "An income stream cannot be delayed and removed together."
            )

        if (self.one_off_amount_minor is None) != (
            self.one_off_date is None
        ):
            raise ValueError(
                "oneOffAmountMinor and oneOffDate must be supplied together."
            )

        if (self.recurring_bill_index is None) != (
            self.changed_bill_amount_minor is None
        ):
            raise ValueError(
                "recurringBillIndex and changedBillAmountMinor "
                "must be supplied together."
            )

        has_one_off = self.one_off_amount_minor is not None
        has_bill_change = self.recurring_bill_index is not None

        if not (has_income_action or has_one_off or has_bill_change):
            raise ValueError("At least one scenario change is required.")

        if self.one_off_amount_minor == 0:
            raise ValueError("A one-off amount cannot be zero.")

        # abs(MIN_MINOR) exceeds the supported signed 64-bit range.
        if self.one_off_amount_minor == MIN_MINOR:
            raise ValueError(
                "One-off expense is outside the supported money range."
            )

        if self.one_off_date is not None:
            earliest = self.forecast_request.as_of_date + timedelta(days=1)
            latest = (
                self.forecast_request.as_of_date
                + timedelta(days=self.forecast_request.horizon_days)
            )

            if not earliest <= self.one_off_date <= latest:
                raise ValueError(
                    "oneOffDate must fall inside the forecast horizon."
                )

        return self


class ScenarioResponse(StrictModel):
    contract_version: str = Field(alias="contractVersion")
    currency_code: str = Field(alias="currencyCode")
    service_status: str = Field(alias="serviceStatus")

    baseline_forecast: ForecastResponse = Field(
        alias="baselineForecast"
    )
    scenario_forecast: ForecastResponse = Field(
        alias="scenarioForecast"
    )


def run_scenario(request: ScenarioRequest) -> ScenarioResponse:
    """
    Calculate baseline and modified forecasts using the same seed.

    This function does not access a database or persist scenario data.
    Java remains responsible for authorization and persistence.
    """
    base = request.forecast_request

    scenario_income = list(base.income_streams)
    scenario_bills = list(base.recurring_bills)

    # Delay or remove one selected income stream.
    if request.income_stream_index is not None:
        index = request.income_stream_index

        if index >= len(scenario_income):
            raise ValueError("Selected income stream does not exist.")

        if request.remove_income:
            scenario_income.pop(index)

        else:
            selected = scenario_income[index]

            scenario_income[index] = selected.model_copy(
                update={
                    "expected_next_date": (
                        selected.expected_next_date
                        + timedelta(days=request.delay_days)
                    )
                }
            )

    # Change one selected recurring bill amount.
    if request.recurring_bill_index is not None:
        index = request.recurring_bill_index

        if index >= len(scenario_bills):
            raise ValueError("Selected recurring bill does not exist.")

        selected = scenario_bills[index]

        scenario_bills[index] = selected.model_copy(
            update={
                "mean_amount_minor": request.changed_bill_amount_minor
            }
        )

    # Add a one-time income or expense.
    if request.one_off_amount_minor is not None:
        amount = request.one_off_amount_minor
        event_date = request.one_off_date

        if amount > 0:
            # A 366-day cadence ensures it occurs only once
            # within the maximum 90-day forecast horizon.
            scenario_income.append(
                IncomeStreamInput(
                    meanAmountMinor=amount,
                    cadenceDays=366,
                    expectedNextDate=event_date,
                    coefficientVariation=0.0,
                    meanLatenessDays=0.0,
                    reliabilityScore=100,
                    amountSamplesMinor=[amount],
                )
            )

        else:
            scenario_bills.append(
                RecurringBillInput(
                    meanAmountMinor=abs(amount),
                    intervalDays=366,
                    nextDueDate=event_date,
                    amountTolerancePercent=0.0,
                )
            )

    modified_request = base.model_copy(
        update={
            "income_streams": scenario_income,
            "recurring_bills": scenario_bills,
        }
    )

    # Both calculations use the same original seed.
    baseline = generate_forecast(base)
    scenario = generate_forecast(modified_request)

    return ScenarioResponse(
        contractVersion=base.contract_version,
        currencyCode=base.currency_code,
        serviceStatus="SUCCESS",
        baselineForecast=baseline,
        scenarioForecast=scenario,
    )
