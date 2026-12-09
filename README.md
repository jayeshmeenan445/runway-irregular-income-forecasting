# Runway

**Runway** is a local-first cash-flow planning application designed for people with irregular income, including freelancers, gig workers, delivery riders, and small business owners.

Traditional budgeting applications focus on how much money you have spent. Runway focuses on a more important question:

**Is it safe to spend this money, and will I have enough to cover my expenses over the next 30–90 days?**

Users can import bank statements without connecting their bank accounts. Runway analyzes income patterns, recurring expenses, spending behavior, and cash-flow risks to provide forecasts, safe-to-spend estimates, and financial insights.

The application uses a **Java + Python hybrid architecture**. Java owns the application and all financial data. Python provides a separate, local analytics service for forecasting, backtesting, and scenario calculations.

---

## Features

### Account management and security
- User registration, login, and logout.
- Password hashing using Argon2.
- Session-based authentication and CSRF protection.
- Multiple financial accounts per user.
- User-scoped access to financial records.
- Login throttling after repeated failed attempts.
- Audit logging for sensitive application activities.

### Bank statement ingestion
- Import CSV files and text-based PDF statements.
- Upload files up to the configured 5 MB limit.
- Preview extracted transactions before importing.
- Map date, description, amount, debit, credit, and optional balance columns.
- Save import mappings for reuse.
- Detect duplicate files and prevent duplicate transaction imports.
- Maintain import history and a searchable transaction ledger.

Scanned or image-only PDFs are not supported. PDF extraction is heuristic because bank statement formats vary. Always inspect the preview before confirming an import.

A synthetic sample CSV is available at `/imports/sample.csv`.

### Transaction categorization
- Built-in keyword-based categorization.
- Java-based Naive Bayes categorization.
- Merchant normalization.
- User corrections and learned categorization rules.
- Uncategorized transaction handling.

### Income and recurring expenses
- Identify income streams by normalized payer.
- Analyze payment frequency and amount variation.
- Estimate payment reliability and lateness.
- Detect recurring bills from transaction history.
- Estimate upcoming bill dates and amounts.

### Cash-flow forecasting
- Generate 30, 60, and 90-day cash-flow forecasts.
- Use seeded Monte Carlo simulations.
- Calculate daily P10, P50, and P90 balance estimates.
- Account for income variability, recurring bills, and historical variable spending.
- Include explicit forecast assumptions.
- Backtest forecasts using rolling-origin historical evaluation.

Forecasts are estimates based on available transaction history, not guarantees of future balances.

### Safe-to-spend
- Estimate how much money is available for discretionary spending.
- Account for upcoming recurring bills.
- Include configurable tax set-asides and financial buffers.
- Show the components used in the calculation.

### What-if scenarios
- Model changes to income streams.
- Simulate one-off income or expenses.
- Explore changes to recurring bill amounts.
- Recalculate forecasts using the analytics service.
- Save and compare scenarios.

### Shortfall alerts
- Check forecast results for potential cash-flow shortfalls.
- Identify projected dates when balances fall below zero or the configured buffer.
- Generate deduplicated in-app alerts.
- Provide suggested actions for addressing potential shortfalls.

Alerts are evaluated on demand when relevant application pages load; they do not depend on a background scheduler.

### Leak detection
- Identify bank fees.
- Detect potentially duplicated subscriptions.
- Identify recurring subscription price increases.
- Analyze avoidable charges from transaction history.

### Additional capabilities
- Forecast history and backtesting.
- Income and recurring-bill analysis.
- Financial activity and audit history.
- Local synthetic statement data for testing.

---

## Architecture

Runway is built as a Java modular monolith with a separate Python analytics service.

```mermaid
flowchart TB
    U[User / Browser]
    J[Java Spring Boot Application]
    S[Spring Security]
    DB[(H2 Database)]
    I[Statement Ingestion]
    L[Ledger and Categorization]
    C[Income, Bills and Cash Flow]
    F[Forecast and Scenario Integration]
    P[Python FastAPI Analytics Service]

    U --> J
    J --> S
    J --> I
    J --> L
    J --> C
    J --> F
    S --> DB
    I --> DB
    L --> DB
    C --> DB
    F --> DB
    F <-->|Versioned HTTP/JSON| P
```

### Java application

Java 21 and Spring Boot are responsible for:

- User authentication and authorization.
- Account management.
- Database access and persistence.
- Statement upload and parsing.
- Transaction storage and categorization.
- Income and recurring-bill analysis.
- Safe-to-spend calculations.
- Scenario orchestration.
- Alerts and user-facing workflows.
- Forecast integration and result persistence.

### Python analytics service

Python 3.12+ and FastAPI provide computational analytics:

- Seeded Monte Carlo cash-flow forecasting.
- P10/P50/P90 forecast calculations.
- Rolling-origin forecast backtesting.
- What-if scenario calculations.

Python is stateless. It does not connect to the application database, store user records, or handle browser authentication.

### Java–Python communication

The services communicate through a versioned HTTP/JSON contract over localhost.

The Java application:
1. Authenticates the user and validates record ownership.
2. Retrieves the required financial information from its database.
3. Sends a bounded analytics request with an explicit date, currency, integer monetary values, and deterministic seed.
4. Validates the analytics response.
5. Presents and persists the results.

The Python service binds to `127.0.0.1:8091`. Requests require a service-to-service bearer token.

All monetary values crossing the boundary use integer minor units and an ISO 4217 currency code. Python does not represent money using floating-point values.

If Python is unavailable, Java-owned functionality remains usable. Forecast-dependent features display an unavailable state instead of fabricating forecast results.

See [java-python-boundary.md](java-python-boundary.md) and [docs/analytics-contract-v1.md](docs/analytics-contract-v1.md) for further details.

---

## Technology Stack

| Area | Technology |
|---|---|
| Primary language | Java 21 |
| Application framework | Spring Boot 3.x |
| Build tool | Maven Wrapper |
| Frontend | Thymeleaf, HTML, CSS, HTMX |
| Charts | Chart.js |
| Security | Spring Security, Argon2 |
| Persistence | Spring Data JPA |
| Local database | H2 file database |
| Database migrations | Flyway |
| PDF parsing | Apache PDFBox |
| CSV processing | Jackson CSV |
| Analytics service | Python 3.12+, FastAPI |
| Python server | Uvicorn |
| Python validation | Pydantic |
| Java testing | JUnit 5, AssertJ, jqwik, Spring Test |
| Python testing | pytest |

Frontend libraries are served locally from the application's static resources. No runtime CDN dependency is required.

---

## Requirements

### Java application
- Java 21
- Maven Wrapper (included in the repository)

### Python analytics service
- Python 3.12 or 3.13
- pip

### Local development
- No Docker required.
- No Node.js or npm required.
- No Redis required.
- No local PostgreSQL installation required.
- No cloud account or paid API key required.

The default local profile uses an H2 file database at `./data/runway`.

---

## Running locally

### 1. Start the Java application

Open PowerShell in the project root:

```powershell
.\mvnw.cmd spring-boot:run
```

Open:

http://localhost:8080

The application uses the local profile by default and stores its H2 database under `./data`.

Java-owned features can run without the Python service. Forecast-dependent functionality requires the analytics service.

### 2. Set up the Python analytics service

Open a second PowerShell terminal:

```powershell
cd analytics-service

python --version

python -m venv .venv

.\.venv\Scripts\Activate.ps1

python -m pip install --upgrade pip

python -m pip install -e ".[test]"
```

### 3. Configure the service token

Generate a token in the Python service terminal:

```powershell
$bytes = New-Object byte[] 32
[Security.Cryptography.RandomNumberGenerator]::Fill($bytes)
$env:RUNWAY_ANALYTICS_TOKEN = [Convert]::ToBase64String($bytes)
```

Keep this terminal open. The generated token must also be configured in the Java application terminal.

Do not commit the token or place it in source control.

### 4. Start the Python service

In the same terminal:

```powershell
python -m runway_analytics
```

The service listens on:

http://127.0.0.1:8091

Its health endpoint is:

http://127.0.0.1:8091/health

### 5. Connect Java to Python

In the Java application terminal, configure the same token:

```powershell
$env:RUNWAY_ANALYTICS_TOKEN = "PASTE_THE_SAME_TOKEN_HERE"
```

Then start or restart the Java application:

```powershell
.\mvnw.cmd spring-boot:run
```

Both processes must use the same token for authenticated analytics requests.

---

## Configuration

Application configuration can be overridden through environment variables.

| Variable | Purpose | Default |
|---|---|---|
| `SERVER_PORT` | Java application port | `8080` |
| `RUNWAY_ANALYTICS_URL` | Python service URL | `http://127.0.0.1:8091` |
| `RUNWAY_ANALYTICS_TOKEN` | Service authentication token | Empty |
| `RUNWAY_COOKIE_SECURE` | Secure session cookie setting | `true` |
| `RUNWAY_DB_URL` | CI database connection URL | PostgreSQL URL |
| `RUNWAY_DB_USERNAME` | CI database username | Required in CI |
| `RUNWAY_DB_PASSWORD` | CI database password | Required in CI |

The local profile configures H2 automatically. The CI profile is intended for PostgreSQL integration testing.

---

## Testing and verification

### Java tests

Run the complete Maven verification:

```powershell
.\mvnw.cmd clean verify
```

The Java test suite covers areas including:

- Money calculations and properties.
- Account and user-data isolation.
- Authentication and login throttling.
- Statement parsing and import idempotency.
- Transaction categorization.
- Income and recurring-bill analysis.
- Safe-to-spend calculations.
- Forecast request and response validation.
- Java–Python HTTP integration.
- Backtesting and scenario persistence.
- Shortfall alert behavior.

### Python tests

From the `analytics-service` directory, activate the virtual environment and run:

```powershell
python -m pytest
```

The Python tests cover:

- Forecast engine behavior.
- Forecast response validation.
- Deterministic simulation.
- Backtesting.
- Scenario calculations.
- Analytics API authentication and validation.

Python tests can run independently of the Java application.

### Latest reported Java verification

The latest full Maven test run reported:

- **94 tests**
- **0 failures**
- **0 errors**
- **1 skipped**
- **BUILD SUCCESS**

The skipped test is a manual database diagnostic that requires exclusive access to the local database.

---

## Data safety and limitations

- Runway processes bank statement files locally.
- No bank login or bank credentials are required.
- Raw statement files are parsed in memory rather than retained as uploaded documents.
- Use synthetic financial data when testing.
- Never upload account passwords, PINs, card security codes, or other credentials.
- Back up the `data` directory before changing database migrations.
- Scanned/image-only PDFs are not supported.
- PDF extraction depends on the structure of the statement.
- Forecasts depend on the quality and quantity of historical transactions.
- Forecast results are estimates and should not be treated as guaranteed financial outcomes.
- If the Python service is unavailable, analytics-dependent functionality is unavailable, but core Java workflows continue to operate.

---

## Project Status

| Phase | Scope | Status |
|---|---|---|
| Phase 0 | Project scaffold, configuration, database baseline and security foundation | Implemented |
| Phase 1 | Identity, accounts and audit logging | Implemented |
| Phase 2 | Statement ingestion, transaction ledger and duplicate protection | Implemented |
| Phase 3 | Transaction categorization and learned corrections | Implemented |
| Phase 4 | Income streams, recurring bills and leak detection | Implemented |
| Phase 5 | Python analytics service, forecasting, backtesting and safe-to-spend integration | Implemented |
| Phase 6 | What-if scenarios, shortfall alerts and additional application workflows | In progress / under verification |
| Phase 7 | CI, final documentation, smoke tests and release packaging | Pending |

---

## Repository Structure

```text
runway/
├── analytics-service/
│   ├── runway_analytics/
│   │   ├── backtesting.py
│   │   ├── engine.py
│   │   ├── main.py
│   │   ├── models.py
│   │   └── scenarios.py
│   ├── tests/
│   ├── pyproject.toml
│   └── README.md
├── docs/
│   ├── analytics-contract-v1.md
│   ├── phase5a-java-integration.md
│   └── adr/
├── migration-archive/
├── src/
│   ├── main/
│   │   ├── java/com/runway/
│   │   └── resources/
│   │       ├── db/migration/
│   │       ├── static/
│   │       └── templates/
│   └── test/
├── mvnw
├── mvnw.cmd
├── pom.xml
├── java-python-boundary.md
└── README.md
```

---

## License and Development

Runway is developed as a local-first project using free and open-source technologies.

The application is intended for local development and experimentation. It does not require public hosting, paid services, or external bank integrations.

Contributions and improvements should preserve the core architecture:

- Java remains the owner of application data and business workflows.
- Python remains a stateless analytics service.
- Financial amounts remain represented as integer minor units.
- User data must remain isolated and protected.
- Core application functionality must not depend on the availability of Python analytics.
