# Phase 5A — Java to Python forecast integration

This increment adds the Java-side v1 analytics client, account-scoped input assembly,
response validation, forecast persistence and a dedicated Chart.js forecast page.
It does not change or add a Flyway migration.

## Configuration

Java reads these environment-backed properties:

- `RUNWAY_ANALYTICS_URL` (default `http://127.0.0.1:8091`)
- `RUNWAY_ANALYTICS_TOKEN` (required; same value as the Python process)

The analytics client uses a 2-second connection timeout and a 20-second response
timeout. Missing token or service failures produce an explicit unavailable message;
there is no heuristic or stale-forecast fallback.

## Starting the two processes (PowerShell)

Create a token once and store it in the current Windows user environment:

```powershell
$bytes = New-Object byte[] 32
[Security.Cryptography.RandomNumberGenerator]::Fill($bytes)
$token = [Convert]::ToBase64String($bytes)
[Environment]::SetEnvironmentVariable("RUNWAY_ANALYTICS_TOKEN", $token, "User")
$env:RUNWAY_ANALYTICS_TOKEN = $token
```

In the same terminal, start Python from `analytics-service`:

```powershell
Set-Location .\analytics-service
.\.venv\Scripts\Activate.ps1
python -m runway_analytics
```

Open a **new** PowerShell terminal so the user-level environment variable is loaded,
then start Java from the project root:

```powershell
Set-Location C:\Users\DELL\runway
.\mvnw.cmd spring-boot:run
```

Do not paste the token into source files, ZIP archives or chat messages.

## Balance safety

The starting balance is derived from the latest imported `balance_minor` value,
then transactions on later dates are added. The account opening balance is never
used as a fallback. If no imported running balance exists, generation stops with
an actionable message. If multiple distinct running balances exist on the latest
statement date, generation also stops because the current schema does not retain
source-row order for same-day transactions. It will not guess which balance is last.

Transactions on the balance anchor date are not re-added; the anchor's running
balance is assumed to include that statement date. The forecast history uses up
to 180 calendar days of account debits, excludes active recurring-bill merchant
matches, and uses accepted income streams only. The v1 contract represents monthly
bill schedules as 30-day intervals, so later monthly dates are an approximation.

## Verification

Python source tests after this patch pass: `16 passed`. Run the Java
verification on the development machine after applying the patch:

```powershell
.\mvnw.cmd clean verify
```

The patch reuses the existing `forecast_snapshot` and `forecast_point` tables.
It does not reset, delete or migrate the local H2 database.
