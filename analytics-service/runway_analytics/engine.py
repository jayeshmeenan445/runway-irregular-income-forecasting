from __future__ import annotations

import math
import random
from datetime import date, timedelta
from decimal import Decimal, ROUND_HALF_UP

from .models import (
    CONTRACT_VERSION,
    MAX_MINOR,
    MIN_MINOR,
    ForecastPoint,
    ForecastRequest,
    ForecastResponse,
)


def _money_from_multiplier(amount_minor: int, multiplier: float) -> int:
    """Apply a statistical multiplier while retaining integer minor units."""
    scaled = Decimal(amount_minor) * Decimal(str(multiplier))
    return int(scaled.quantize(Decimal("1"), rounding=ROUND_HALF_UP))


def _income_amount(rng: random.Random, mean_minor: int, cv: float) -> int:
    if cv <= 0:
        return mean_minor
    sigma = (Decimal(str((1.0 + cv * cv))).ln()).sqrt()
    sigma_float = float(sigma)
    mu = -0.5 * sigma_float * sigma_float
    multiplier = rng.lognormvariate(mu, sigma_float)
    return max(1, _money_from_multiplier(mean_minor, multiplier))


def _quantile(values: list[int], probability: float) -> int:
    """Return the empirical nearest-rank quantile without interpolating money."""
    if not values:
        raise ValueError("Cannot calculate a quantile from an empty sample.")
    if not 0.0 <= probability <= 1.0:
        raise ValueError("Quantile probability must be between zero and one.")
    ordered = sorted(values)
    index = max(0, math.ceil(probability * len(ordered)) - 1)
    return ordered[index]


def _poisson_count(rng: random.Random, rate: float) -> int:
    """Sample the number of variable-spend events for one forecast day."""
    if rate <= 0:
        return 0
    if rate >= 30:
        return max(0, int(round(rng.gauss(rate, rate ** 0.5))))

    threshold = math.exp(-rate)
    product = 1.0
    count = 0
    while product > threshold:
        count += 1
        product *= rng.random()
    return count - 1


def _weekday_observation_days(as_of: date, observed_days: int) -> list[int]:
    counts = [0] * 7
    for offset in range(observed_days):
        counts[(as_of - timedelta(days=offset)).weekday()] += 1
    return counts


def _validate_minor(value: int) -> int:
    if value < MIN_MINOR or value > MAX_MINOR:
        raise OverflowError("Simulated balance exceeds signed 64-bit minor-unit range")
    return value


def generate_forecast(request: ForecastRequest) -> ForecastResponse:
    """Run a deterministic, seeded Monte Carlo balance forecast."""
    rng = random.Random(request.seed)
    horizon_end = request.as_of_date + timedelta(days=request.horizon_days)
    holiday_dates = set(request.holiday_dates)

    expenses_by_weekday: list[list[int]] = [[] for _ in range(7)]
    all_expenses: list[int] = []
    for expense in request.variable_spending_history.expenses:
        expenses_by_weekday[expense.weekday].append(expense.amount_minor)
        all_expenses.append(expense.amount_minor)

    observed_weekday_days = _weekday_observation_days(
        request.as_of_date,
        request.variable_spending_history.observed_days,
    )

    # One list of simulated balances per forecast day. Day zero is the
    # supplied current balance and is not a simulated future day.
    daily_balances: list[list[int]] = [
        [] for _ in range(request.horizon_days + 1)
    ]

    for _simulation in range(request.simulation_runs):
        balance = request.current_balance_minor
        income_events: dict[date, list[tuple[int, float, int, list[int]]]] = {}
        bill_events: dict[date, list[tuple[int, float]]] = {}

        for stream in request.income_streams:
            due_date = stream.expected_next_date
            while due_date <= horizon_end:
                if stream.mean_lateness_days <= 0:
                    delay_days = 0
                else:
                    delay_stddev = max(0.5, stream.mean_lateness_days * 0.35)
                    delay_days = max(
                        0,
                        int(round(rng.gauss(stream.mean_lateness_days, delay_stddev))),
                    )
                arrival_date = due_date + timedelta(days=delay_days)
                if arrival_date <= horizon_end:
                    income_events.setdefault(arrival_date, []).append(
                        (
                            stream.mean_amount_minor,
                            stream.coefficient_variation,
                            stream.reliability_score,
                            stream.amount_samples_minor,
                        )
                    )
                due_date += timedelta(days=stream.cadence_days)

        for bill in request.recurring_bills:
            due_date = bill.next_due_date
            while due_date <= horizon_end:
                tolerance = bill.amount_tolerance_percent / 100.0
                multiplier = rng.uniform(1.0 - tolerance, 1.0 + tolerance)
                bill_events.setdefault(due_date, []).append(
                    (bill.mean_amount_minor, multiplier)
                )
                due_date += timedelta(days=bill.interval_days)

        run_balances = [request.current_balance_minor]
        for day_offset in range(1, request.horizon_days + 1):
            current_date = request.as_of_date + timedelta(days=day_offset)

            for amount_minor, cv, reliability_score, amount_samples in income_events.get(current_date, []):
                if rng.random() < reliability_score / 100.0:
                    sampled_amount = (
                        rng.choice(amount_samples)
                        if amount_samples
                        else _income_amount(rng, amount_minor, cv)
                    )
                    balance = _validate_minor(balance + sampled_amount)

            for amount_minor, multiplier in bill_events.get(current_date, []):
                balance = _validate_minor(
                    balance - _money_from_multiplier(amount_minor, multiplier)
                )

            weekday = current_date.weekday()
            weekday_pool = expenses_by_weekday[weekday]
            weekday_days = max(1, observed_weekday_days[weekday])
            expected_events = len(weekday_pool) / weekday_days
            event_count = _poisson_count(rng, expected_events)

            for _event in range(event_count):
                pool = weekday_pool or all_expenses
                if not pool:
                    break
                expense_minor = rng.choice(pool)
                multiplier = (
                    request.weekend_spending_multiplier
                    if weekday >= 5
                    else 1.0
                )
                if current_date in holiday_dates:
                    multiplier *= request.holiday_spending_multiplier
                balance = _validate_minor(
                    balance - _money_from_multiplier(expense_minor, multiplier)
                )
            run_balances.append(balance)

        for day_index, simulated_balance in enumerate(run_balances):
            daily_balances[day_index].append(simulated_balance)

    points = []
    for day_offset, balances in enumerate(daily_balances):
        forecast_date = request.as_of_date + timedelta(days=day_offset)
        points.append(
            ForecastPoint(
                dayOffset=day_offset,
                forecastDate=forecast_date,
                p10Minor=_quantile(balances, 0.10),
                p50Minor=_quantile(balances, 0.50),
                p90Minor=_quantile(balances, 0.90),
            )
        )

    assumptions = [
        "Income amounts are bootstrapped from supplied historical samples; streams without samples use their mean and coefficient of variation.",
        "Income arrivals are adjusted using historical mean lateness and reliability.",
        "Recurring bills are scheduled using their detected next due dates and intervals.",
        "Variable expenses are bootstrapped by weekday from supplied transaction history.",
        f"Weekend variable spending multiplier: {request.weekend_spending_multiplier:.2f}.",
        f"Holiday variable spending multiplier: {request.holiday_spending_multiplier:.2f}.",
        "P10, P50 and P90 are empirical simulation quantiles, not guarantees.",
    ]

    return ForecastResponse(
        contractVersion=CONTRACT_VERSION,
        currencyCode=request.currency_code,
        serviceStatus="SUCCESS",
        simulationRuns=request.simulation_runs,
        seed=request.seed,
        assumptions=assumptions,
        points=points,
    )
