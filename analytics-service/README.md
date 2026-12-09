# Runway analytics service

Stateless Python service for seeded Monte Carlo cash-flow forecasts. Java remains
Runway's only system of record and the only component that reads or writes the
application database.

## Requirements

- Python 3.12 or 3.13
- No database, Docker, Node.js, Redis, or cloud service

## Install

From this directory, create and activate a virtual environment, then install the
pinned dependencies:

```powershell
python -m venv .venv
.\.venv\Scripts\Activate.ps1
python -m pip install --upgrade pip
python -m pip install -e ".[test]"
```

## Configure and run

Set the same high-entropy token in the Java application configuration and the
analytics process. Do not commit the token.

```powershell
$bytes = New-Object byte[] 32
[Security.Cryptography.RandomNumberGenerator]::Fill($bytes)
$env:RUNWAY_ANALYTICS_TOKEN = [Convert]::ToBase64String($bytes)
python -m runway_analytics
```

The service binds only to `127.0.0.1:8091`. The unauthenticated `/health`
endpoint reports process health. Forecast requests require
`Authorization: Bearer <token>`.

## Test

```powershell
python -m pytest
```

## Contract v1

`POST /api/v1/forecast` accepts JSON with `contractVersion: "1"`, an ISO 4217
`currencyCode`, `asOfDate`, `currentBalanceMinor`, `horizonDays` (30, 60, or 90),
`simulationRuns` (100–10,000), a deterministic `seed`, detected income streams,
recurring bills, weekday-tagged variable spending history, and optional holiday
dates. Every money amount in the request and response is an integer minor-unit
amount. Statistical coefficients are floating-point values and are not money.

Income amount samples are bootstrapped with replacement when supplied. If no
samples are available, the engine uses the stream mean and coefficient of
variation. Variable expenses are bootstrapped by weekday. Weekend and supplied
holiday multipliers are explicit request assumptions.

The response contains one point for day zero and one for each forecast day.
Each point contains integer `p10Minor`, `p50Minor`, and `p90Minor` values and
satisfies `P10 <= P50 <= P90`. Quantiles are empirical nearest-rank selections
from the seeded simulations. Forecasts are estimates, not guarantees.

Python does not connect to the Runway database, store user data, or serve browser
traffic. Java must authorize the user, build the minimized payload, validate the
response and persist snapshots and points.
