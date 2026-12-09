# Java–Python Boundary — Runway Analytics Architecture

## Overview

Runway uses a Java–Python hybrid architecture. The Java application is the
system of record and the only component that touches the database, authenticates
users, and serves browser traffic. The Python analytics service is a stateless
computation engine that performs Monte Carlo forecasting, backtesting, and
scenario analysis.

```
Browser ──► Java (Spring Boot) ──► H2/PostgreSQL (Flyway)
                  │
                  │ HTTP/JSON (contractVersion, service token, integer minor units)
                  ▼
           Python (FastAPI, 127.0.0.1 only, no DB)
```

## Ownership Boundaries

### Java exclusively owns
- Authentication and authorization (Argon2, CSRF, secure sessions, login
  throttling, security headers / CSP)
- Users, sessions, accounts, transactions, categories, bills, income streams
- Database access, schema and Flyway migrations
- Audit logs
- User-facing pages (Thymeleaf), APIs and HTMX endpoints
- Persistence of analytics results (forecast snapshots, points, scenarios, alerts)

### Python exclusively performs (stateless analytics)
- Monte Carlo forecasting (seeded, deterministic)
- Forecast quantiles (P10 / P50 / P90)
- Rolling-origin backtesting (no future-data leakage)
- Computational scenario analysis (what-if)

### Hard rules
- Python NEVER connects to the application database.
- Python NEVER persists financial data.
- Python binds exclusively to `127.0.0.1` and uses a service-to-service token.
- Java authorizes the user, selects and minimizes the required data, calls
  Python, validates every response, and persists results.
- Core Java features must keep working when Python is unavailable.

## Money representation across the boundary

All monetary values crossing the boundary are **integer minor units** (a JSON
integer) plus an ISO 4217 `currencyCode` (a 3-letter string). No `float`/`double`
is ever used to represent money on either side. Python may use floating point for
statistical probabilities and coefficients only.

Example forecast point:
```json
{ "dayOffset": 0, "forecastDate": "2026-12-06",
  "p10Minor": 120000, "p50Minor": 135000, "p90Minor": 150000,
  "currencyCode": "INR" }
```

## Contract versioning

Contract v1 uses `POST /api/v1/forecast`. Every request and response carries
`contractVersion`. The request includes the account currency, as-of date, current
balance in minor units, horizon, simulation count and seed, detected income
streams, recurring bills, weekday-tagged variable-spending history and optional
holiday dates. See `docs/analytics-contract-v1.md` for the complete JSON schema
and examples.

The Java client rejects responses whose `contractVersion` it does not support,
and the Python service rejects requests with unsupported versions. The contract
is versioned so the two services can evolve independently.

## Service authentication

The service token is supplied via an environment variable / external
configuration on both sides. Secrets are never committed. The token is sent in an
`Authorization: Bearer <token>` header and validated by the Python service.

## Failure handling

Java applies connection and read timeouts and bounded request sizes. On timeout,
unavailable service, or invalid response, Java degrades gracefully: the forecast
dashboard shows a clear "analytics unavailable" state and all core workflows
(imports, categorization, bills, leaks, accounts) continue to function.