from datetime import date

import pytest


@pytest.fixture

def valid_payload() -> dict:
    return {
        "contractVersion": "1",
        "currencyCode": "INR",
        "asOfDate": "2026-12-06",
        "currentBalanceMinor": 1250000,
        "horizonDays": 30,
        "simulationRuns": 200,
        "seed": 12345,
        "incomeStreams": [
            {
                "meanAmountMinor": 4500000,
                "cadenceDays": 30,
                "expectedNextDate": "2026-12-15",
                "coefficientVariation": 0.12,
                "meanLatenessDays": 2.0,
                "reliabilityScore": 95,
                "amountSamplesMinor": [4300000, 4500000, 4700000],
            }
        ],
        "recurringBills": [
            {
                "meanAmountMinor": 1800000,
                "intervalDays": 30,
                "nextDueDate": "2026-12-20",
                "amountTolerancePercent": 3.0,
            }
        ],
        "variableSpendingHistory": {
            "observedDays": 180,
            "expenses": [
                {"amountMinor": 25000, "weekday": 0},
                {"amountMinor": 40000, "weekday": 5},
                {"amountMinor": 18000, "weekday": 6},
            ],
        },
        "holidayDates": ["2026-12-25"],
        "weekendSpendingMultiplier": 1.1,
        "holidaySpendingMultiplier": 1.1,
    }
