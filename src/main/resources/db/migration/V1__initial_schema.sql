CREATE TABLE app_user (
    id VARCHAR(36) PRIMARY KEY,
    email VARCHAR(254) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    display_name VARCHAR(100) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT uq_app_user_email UNIQUE (email)
);

CREATE TABLE account (
    id VARCHAR(36) PRIMARY KEY,
    user_id VARCHAR(36) NOT NULL,
    name VARCHAR(100) NOT NULL,
    currency_code CHAR(3) NOT NULL,
    opening_balance_minor BIGINT NOT NULL,
    opened_on DATE NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT uq_account_owner UNIQUE (id, user_id),
    CONSTRAINT fk_account_user
        FOREIGN KEY (user_id) REFERENCES app_user(id)
);

CREATE INDEX idx_account_user
    ON account(user_id);

CREATE TABLE cashflow_settings (
    id VARCHAR(36) PRIMARY KEY,
    account_id VARCHAR(36) NOT NULL,
    user_id VARCHAR(36) NOT NULL,
    tax_rate_percent DECIMAL(5,2) NOT NULL DEFAULT 0,
    buffer_minor BIGINT NOT NULL DEFAULT 0,
    fx_tolerance_percent DECIMAL(5,2) NOT NULL DEFAULT 0.50,
    forecast_runs INTEGER NOT NULL DEFAULT 2000,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT uq_cashflow_account UNIQUE (account_id, user_id),
    CONSTRAINT fk_settings_account
        FOREIGN KEY (account_id, user_id)
        REFERENCES account(id, user_id),
    CONSTRAINT ck_tax_rate
        CHECK (tax_rate_percent >= 0 AND tax_rate_percent <= 100),
    CONSTRAINT ck_buffer
        CHECK (buffer_minor >= 0),
    CONSTRAINT ck_forecast_runs
        CHECK (forecast_runs BETWEEN 100 AND 10000)
);

CREATE TABLE statement_import (
    id VARCHAR(36) PRIMARY KEY,
    account_id VARCHAR(36) NOT NULL,
    user_id VARCHAR(36) NOT NULL,
    content_sha256 CHAR(64) NOT NULL,
    original_filename VARCHAR(255) NOT NULL,
    import_status VARCHAR(30) NOT NULL,
    total_rows INTEGER NOT NULL DEFAULT 0,
    imported_rows INTEGER NOT NULL DEFAULT 0,
    skipped_rows INTEGER NOT NULL DEFAULT 0,
    error_rows INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL,
    CONSTRAINT uq_import_owner UNIQUE (id, user_id),
    CONSTRAINT uq_import_hash
        UNIQUE (account_id, user_id, content_sha256),
    CONSTRAINT fk_import_account
        FOREIGN KEY (account_id, user_id)
        REFERENCES account(id, user_id)
);

CREATE INDEX idx_import_account_date
    ON statement_import(account_id, created_at);

CREATE TABLE import_column_mapping (
    id VARCHAR(36) PRIMARY KEY,
    account_id VARCHAR(36) NOT NULL,
    user_id VARCHAR(36) NOT NULL,
    mapping_name VARCHAR(100) NOT NULL,
    date_column VARCHAR(100) NOT NULL,
    date_format VARCHAR(50) NOT NULL,
    description_column VARCHAR(100) NOT NULL,
    amount_column VARCHAR(100),
    debit_column VARCHAR(100),
    credit_column VARCHAR(100),
    balance_column VARCHAR(100),
    original_amount_column VARCHAR(100),
    original_currency_column VARCHAR(100),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT uq_mapping_owner UNIQUE (id, user_id),
    CONSTRAINT uq_mapping_name
        UNIQUE (account_id, user_id, mapping_name),
    CONSTRAINT fk_mapping_account
        FOREIGN KEY (account_id, user_id)
        REFERENCES account(id, user_id),
    CONSTRAINT ck_mapping_amount
        CHECK (
            (amount_column IS NOT NULL
                AND debit_column IS NULL
                AND credit_column IS NULL)
            OR
            (amount_column IS NULL
                AND debit_column IS NOT NULL
                AND credit_column IS NOT NULL)
        )
);

CREATE TABLE ledger_transaction (
    id VARCHAR(36) PRIMARY KEY,
    account_id VARCHAR(36) NOT NULL,
    user_id VARCHAR(36) NOT NULL,
    import_id VARCHAR(36),
    transaction_date DATE NOT NULL,
    description VARCHAR(500) NOT NULL,
    normalized_description VARCHAR(500) NOT NULL,
    amount_minor BIGINT NOT NULL,
    balance_minor BIGINT,
    category VARCHAR(80) NOT NULL DEFAULT 'Uncategorized',
    category_source VARCHAR(30) NOT NULL DEFAULT 'NONE',
    original_amount_minor BIGINT,
    original_currency_code CHAR(3),
    fingerprint CHAR(64) NOT NULL,
    occurrence_index INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT uq_transaction_owner UNIQUE (id, user_id),
    CONSTRAINT uq_transaction_fingerprint
        UNIQUE (account_id, user_id, fingerprint),
    CONSTRAINT fk_transaction_account
        FOREIGN KEY (account_id, user_id)
        REFERENCES account(id, user_id),
    CONSTRAINT fk_transaction_import
        FOREIGN KEY (import_id, user_id)
        REFERENCES statement_import(id, user_id),
    CONSTRAINT ck_original_currency
        CHECK (
            (original_amount_minor IS NULL
                AND original_currency_code IS NULL)
            OR
            (original_amount_minor IS NOT NULL
                AND original_currency_code IS NOT NULL)
        )
);

CREATE INDEX idx_transaction_account_date
    ON ledger_transaction(account_id, transaction_date);

CREATE INDEX idx_transaction_user_date
    ON ledger_transaction(user_id, transaction_date);

CREATE INDEX idx_transaction_category
    ON ledger_transaction(account_id, category);

CREATE TABLE category_rule (
    id VARCHAR(36) PRIMARY KEY,
    user_id VARCHAR(36) NOT NULL,
    normalized_merchant VARCHAR(255) NOT NULL,
    category VARCHAR(80) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT uq_category_rule
        UNIQUE (user_id, normalized_merchant),
    CONSTRAINT fk_category_rule_user
        FOREIGN KEY (user_id) REFERENCES app_user(id)
);

CREATE TABLE income_stream (
    id VARCHAR(36) PRIMARY KEY,
    account_id VARCHAR(36) NOT NULL,
    user_id VARCHAR(36) NOT NULL,
    normalized_payer VARCHAR(255) NOT NULL,
    cadence_days INTEGER NOT NULL,
    mean_amount_minor BIGINT NOT NULL,
    coefficient_variation DECIMAL(12,6) NOT NULL,
    mean_lateness_days DECIMAL(10,3) NOT NULL,
    reliability_score INTEGER NOT NULL,
    occurrences INTEGER NOT NULL,
    expected_next_date DATE,
    computed_at TIMESTAMP NOT NULL,
    CONSTRAINT uq_income_owner UNIQUE (id, user_id),
    CONSTRAINT uq_income_payer
        UNIQUE (account_id, user_id, normalized_payer),
    CONSTRAINT fk_income_account
        FOREIGN KEY (account_id, user_id)
        REFERENCES account(id, user_id),
    CONSTRAINT ck_income_reliability
        CHECK (reliability_score BETWEEN 0 AND 100)
);

CREATE TABLE recurring_bill (
    id VARCHAR(36) PRIMARY KEY,
    account_id VARCHAR(36) NOT NULL,
    user_id VARCHAR(36) NOT NULL,
    normalized_merchant VARCHAR(255) NOT NULL,
    category VARCHAR(80),
    interval_type VARCHAR(20) NOT NULL,
    mean_amount_minor BIGINT NOT NULL,
    amount_tolerance_percent DECIMAL(6,2) NOT NULL,
    occurrences INTEGER NOT NULL,
    next_due_date DATE,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    computed_at TIMESTAMP NOT NULL,
    CONSTRAINT uq_bill_owner UNIQUE (id, user_id),
    CONSTRAINT uq_bill_merchant
        UNIQUE (account_id, user_id, normalized_merchant, interval_type),
    CONSTRAINT fk_bill_account
        FOREIGN KEY (account_id, user_id)
        REFERENCES account(id, user_id)
);

CREATE TABLE forecast_snapshot (
    id VARCHAR(36) PRIMARY KEY,
    account_id VARCHAR(36) NOT NULL,
    user_id VARCHAR(36) NOT NULL,
    forecast_date DATE NOT NULL,
    horizon_days INTEGER NOT NULL,
    seed BIGINT NOT NULL,
    simulation_runs INTEGER NOT NULL,
    assumptions_text VARCHAR(4000) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    CONSTRAINT uq_forecast_owner UNIQUE (id, user_id),
    CONSTRAINT fk_forecast_account
        FOREIGN KEY (account_id, user_id)
        REFERENCES account(id, user_id),
    CONSTRAINT ck_forecast_horizon
        CHECK (horizon_days IN (30, 60, 90))
);

CREATE TABLE forecast_point (
    id VARCHAR(36) PRIMARY KEY,
    snapshot_id VARCHAR(36) NOT NULL,
    user_id VARCHAR(36) NOT NULL,
    day_offset INTEGER NOT NULL,
    forecast_date DATE NOT NULL,
    p10_minor BIGINT NOT NULL,
    p50_minor BIGINT NOT NULL,
    p90_minor BIGINT NOT NULL,
    CONSTRAINT uq_forecast_day
        UNIQUE (snapshot_id, user_id, day_offset),
    CONSTRAINT fk_forecast_point
        FOREIGN KEY (snapshot_id, user_id)
        REFERENCES forecast_snapshot(id, user_id),
    CONSTRAINT ck_forecast_order
        CHECK (
            p10_minor <= p50_minor
            AND p50_minor <= p90_minor
        )
);

CREATE TABLE scenario (
    id VARCHAR(36) PRIMARY KEY,
    account_id VARCHAR(36) NOT NULL,
    user_id VARCHAR(36) NOT NULL,
    name VARCHAR(120) NOT NULL,
    income_stream_id VARCHAR(36),
    delay_days INTEGER NOT NULL DEFAULT 0,
    remove_income BOOLEAN NOT NULL DEFAULT FALSE,
    one_off_amount_minor BIGINT,
    one_off_date DATE,
    recurring_bill_id VARCHAR(36),
    changed_bill_amount_minor BIGINT,
    seed BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT uq_scenario_owner UNIQUE (id, user_id),
    CONSTRAINT fk_scenario_account
        FOREIGN KEY (account_id, user_id)
        REFERENCES account(id, user_id),
    CONSTRAINT fk_scenario_income
        FOREIGN KEY (income_stream_id, user_id)
        REFERENCES income_stream(id, user_id),
    CONSTRAINT fk_scenario_bill
        FOREIGN KEY (recurring_bill_id, user_id)
        REFERENCES recurring_bill(id, user_id),
    CONSTRAINT ck_scenario_delay
        CHECK (delay_days BETWEEN 0 AND 365)
);

CREATE INDEX idx_scenario_account
    ON scenario(account_id, user_id);

CREATE TABLE alert (
    id VARCHAR(36) PRIMARY KEY,
    account_id VARCHAR(36) NOT NULL,
    user_id VARCHAR(36) NOT NULL,
    alert_type VARCHAR(40) NOT NULL,
    dedupe_key VARCHAR(255) NOT NULL,
    severity VARCHAR(20) NOT NULL,
    title VARCHAR(200) NOT NULL,
    message VARCHAR(1000) NOT NULL,
    expected_date DATE,
    gap_minor BIGINT,
    suggested_actions_text VARCHAR(2000) NOT NULL,
    alert_status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMP NOT NULL,
    resolved_at TIMESTAMP,
    CONSTRAINT uq_alert_owner UNIQUE (id, user_id),
    CONSTRAINT uq_alert_dedupe UNIQUE (user_id, dedupe_key),
    CONSTRAINT fk_alert_account
        FOREIGN KEY (account_id, user_id)
        REFERENCES account(id, user_id)
);

CREATE INDEX idx_alert_active
    ON alert(user_id, alert_status, created_at);

CREATE TABLE audit_event (
    id VARCHAR(36) PRIMARY KEY,
    user_id VARCHAR(36),
    action VARCHAR(50) NOT NULL,
    outcome VARCHAR(30) NOT NULL,
    occurred_at TIMESTAMP NOT NULL,
    details VARCHAR(2000),
    CONSTRAINT fk_audit_user
        FOREIGN KEY (user_id) REFERENCES app_user(id)
);

CREATE INDEX idx_audit_user_date
    ON audit_event(user_id, occurred_at);

CREATE TABLE exchange_rate (
    id VARCHAR(36) PRIMARY KEY,
    rate_date DATE NOT NULL,
    base_currency CHAR(3) NOT NULL,
    quote_currency CHAR(3) NOT NULL,
    rate_value DECIMAL(24,12) NOT NULL,
    provider VARCHAR(100) NOT NULL,
    fetched_at TIMESTAMP NOT NULL,
    CONSTRAINT uq_exchange_rate
        UNIQUE (
            rate_date,
            base_currency,
            quote_currency,
            provider
        ),
    CONSTRAINT ck_exchange_rate_positive
        CHECK (rate_value > 0)
);

CREATE INDEX idx_exchange_rate_lookup
    ON exchange_rate(rate_date, base_currency, quote_currency);