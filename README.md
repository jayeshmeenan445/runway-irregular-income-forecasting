# Runway

Runway is a local-first cash-flow planner for people with irregular income. The Java application owns the UI, authentication, persistence, imports, ledger, and workflows. The Python analytics service is introduced in a later phase.

## Requirements

- Java 21
- Maven Wrapper (included)
- No Docker, Node.js, cloud account, or local PostgreSQL is required for local development

## Run locally (Windows PowerShell)

```powershell
.\mvnw.cmd spring-boot:run
```

Open `http://localhost:8080`. The default local profile uses an H2 file database at `./data/runway`.

## Verify

```powershell
.\mvnw.cmd clean verify
```

## Phase 2: statement ingestion

- Upload CSV files and text-based PDFs up to the configured 5 MB limit.
- Preview extracted columns and map date, description, signed amount or debit/credit, and optional balance columns.
- Import rows into the existing V1 `statement_import`, `import_column_mapping`, and `ledger_transaction` tables.
- Re-importing the exact same file for the same account is idempotent.
- Transaction fingerprints include a deterministic occurrence index so repeated identical rows within one statement can be represented without creating duplicates when the same statement is imported again.
- The ledger and import history are scoped to the authenticated user.
- A synthetic sample CSV is available at `/imports/sample.csv`.

Scanned/image-only PDFs are not supported. PDF text extraction is heuristic because bank statement layouts vary; inspect the preview before importing. Rows with invalid dates, descriptions, or amounts are counted as errors and are not inserted.

## Data safety

The application processes files locally. Do not upload account passwords, PINs, card security codes, or other credentials. Use synthetic data when testing. Back up the `data` directory before changing database migrations. The original V1 migration is the active schema baseline; the conflicting legacy V2 file remains archived outside Flyway's migration directory.
## Current project status

- Phase 0/1: implemented.
- Phase 2: statement upload, preview, column mapping, CSV/PDF parsing, import history, transaction ledger, duplicate-file protection, and synthetic sample CSV implemented.
- Phase 2 verification: the latest full test run completed successfully with 94 tests, 0 failures, 0 errors, and 1 skipped. Maven reported `BUILD SUCCESS`.
- The skipped test is a manual database diagnostic; it requires exclusive access to the local database.
