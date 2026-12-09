# Runway analytics contract v1

## Transport

- Method: `POST`
- Path: `/api/v1/forecast`
- Local service address: `http://127.0.0.1:8091`
- Content type: `application/json`
- Authentication: `Authorization: Bearer <RUNWAY_ANALYTICS_TOKEN>`
- Maximum request body: 1 MiB
- Supported contract version: `1`

The token is configured outside source control and is never included in the JSON
body. Python has no database connection and persists no request data.

## Request

```json
{
  "contractVersion": "1",
  "currencyCode": "INR",
  "asOfDate": "2026-12-06",
  "currentBalanceMinor": 4695150,
  "horizonDays": 90,
  "simulationRuns": 2000,
  "seed": 20261206,
  "incomeStreams": [
    {
      "meanAmountMinor": 4500000,
      "cadenceDays": 30,
      "expectedNextDate": "2026-12-15",
      "coefficientVariation": 0.12,
      "meanLatenessDays": 2.0,
      "reliabilityScore": 95,
      "amountSamplesMinor": [4300000, 4500000, 4700000]
    }
  ],
  "recurringBills": [
    {
      "meanAmountMinor": 1800000,
      "intervalDays": 30,
      "nextDueDate": "2026-12-20",
      "amountTolerancePercent": 3.0
    }
  ],
  "variableSpendingHistory": {
    "observedDays": 180,
    "expenses": [
      { "amountMinor": 25000, "weekday": 0 },
      { "amountMinor": 40000, "weekday": 5 },
      { "amountMinor": 18000, "weekday": 6 }
    ]
  },
  "holidayDates": ["2026-12-25"],
  "weekendSpendingMultiplier": 1.10,
  "holidaySpendingMultiplier": 1.10
}
```

All monetary values are JSON integers in the account currency's minor unit.
`amountSamplesMinor` is optional; when present, income amounts are sampled with
replacement from those historical observations. Otherwise, the engine samples a
positive amount using the supplied mean and coefficient of variation.

`weekday` uses ISO/Python numbering: Monday `0` through Sunday `6`. Java must
provide the weekday observations from the account's historical variable debits,
excluding recurring bills already represented separately.

## Response

```json
{
  "contractVersion": "1",
  "currencyCode": "INR",
  "serviceStatus": "SUCCESS",
  "simulationRuns": 2000,
  "seed": 20261206,
  "assumptions": ["..."],
  "points": [
    {
      "dayOffset": 0,
      "forecastDate": "2026-12-06",
      "p10Minor": 4695150,
      "p50Minor": 4695150,
      "p90Minor": 4695150
    }
  ]
}
```

The response contains `horizonDays + 1` points. Day zero is the supplied current
balance. Each point is integer minor units and must satisfy
`p10Minor <= p50Minor <= p90Minor`. The service uses seeded simulation and
empirical nearest-rank quantiles, so identical requests under the same service
version produce identical results.

## Validation and errors

- `401`: missing or invalid bearer token.
- `413`: request body exceeds 1 MiB.
- `422`: invalid fields, unsupported currency, unsupported horizon or contract
  version.
- `503`: service token is not configured.

Java must validate the response contract version, currency, point count, dates,
integer values and quantile ordering before persisting it.
