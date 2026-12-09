# Runway: Java–Python Hybrid — Migration from Java-Only to Hybrid

## Decision Context

The original Java-only architecture lacked stateless analytics capabilities
(Monte Carlo forecasting, backtesting, rolling-origin accuracy measurement). The
team evaluated adding these within Java alone but found the complexity of
implementing numerical computation, seeded random number generation, and
statistical analysis in Java would be high and the code would be harder to
maintain and test.

## New Architecture: Phase 5+

A separate Python analytics service (FastAPI, Uvicorn) performs all
computationally intensive and statistically complex operations. The Java
application remains the system of record — it authorizes users, manages
persistence, selects and minimizes data, calls the Python service, validates
responses, and persists results.

### What Changed

| Area | Before (Java-only) | After (Hybrid) |
|---|---|---|
| Forecasting | Not implemented | Seeded Monte Carlo in Python |
| Backtesting | Not implemented | Rolling-origin in Python |
| FX, alerts, what-if | Same code path | Same code path (calls Python for forecast recompute) |
| Analytics data | N/A | Stored in forecast_snapshot / forecast_point tables |
| Python dependency | None | Optional (service) |

### Java–Python Contract

1. **HTTP POST** to `/api/v1/forecast` (or similar path)
2. **Request body** includes: contractVersion, user-authorized minimized data
   payload, currencyCode, and integer minor-unit monetary values
3. **Service authentication** uses `Authorization: Bearer <token>`; the token is
   configured outside source control and is never included in the JSON body
4. **Response body** includes: contractVersion, P10/P50/P90 minor units,
   currencyCode, service status, seed, simulation count, assumptions and points
5. **Response validation** on Java side rejects unknown versions, malformed
   dates, currency mismatches, non-integer money and unordered quantiles
6. **Connection timeout** and read timeout applied on Java client
7. **Retry / fallback**: core Java workflows work when Python unavailable

### Data Flow (Forecast Example)

```
Java selects user's transactions → builds minimal payload → POST to Python
   Python: Monte Carlo simulation → return {p10, p50, p90, contractVersion}
   Java validates response → persists to forecast_snapshot / forecast_point
   Java displays dashboard → core app unaffected if Python offline
```

### What Stays in Java

- User auth, session management
- Database schema, Flyway migrations
- CRUD for accounts, transactions, categories
- Statement import, CSV/PDF parsing, dedup
- UI rendering (Thymeleaf, HTMX)
- Security (CSRF, CSP, session cookies)
- Non-forecast APIs (transactions list, imports, bills list, etc.)

### What Moves to Python

- Monte Carlo simulation (2000 runs, 30/60/90 day horizons)
- Seeded random number generation
- Rolling-origin backtesting algorithm
- Coefficient of variation, mean lateness, reliability scoring
- Forecast quantile calculation
- Scenario recomputation for what-if
- FX rate parsing (Frankfurter API)