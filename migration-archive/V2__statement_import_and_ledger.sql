CREATE TABLE statement_mapping (
    id VARCHAR(36) PRIMARY KEY,
    user_id VARCHAR(36) NOT NULL,
    account_id VARCHAR(36) NOT NULL,
    date_column VARCHAR(150) NOT NULL,
    date_format VARCHAR(50) NOT NULL,
    description_column VARCHAR(150) NOT NULL,
    amount_column VARCHAR(150),
    debit_column VARCHAR(150),
    credit_column VARCHAR(150),
    balance_column VARCHAR(150),
    original_amount_column VARCHAR(150),
    original_currency_column VARCHAR(150),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT fk_mapping_user
        FOREIGN KEY (user_id) REFERENCES app_user(id),
    CONSTRAINT fk_mapping_account
        FOREIGN KEY (account_id) REFERENCES account(id),
    CONSTRAINT uq_mapping_account UNIQUE (account_id),
    CONSTRAINT chk_mapping_amount
        CHECK (
            amount_column IS NOT NULL
            OR (debit_column IS NOT NULL AND credit_column IS NOT NULL)
        )
);

CREATE TABLE ledger_transaction (
    id VARCHAR(36) PRIMARY KEY,
    user_id VARCHAR(36) NOT NULL,
    account_id VARCHAR(36) NOT NULL,
    transaction_date DATE NOT NULL,
    description VARCHAR(500) NOT NULL,
    normalized_description VARCHAR(500) NOT NULL,
    amount_minor BIGINT NOT NULL,
    currency_code VARCHAR(3) NOT NULL,
    balance_minor BIGINT,
    original_amount_minor BIGINT,
    original_currency_code VARCHAR(3),
    category VARCHAR(80),
    dedupe_hash VARCHAR(64) NOT NULL,
    source_type VARCHAR(20) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    CONSTRAINT fk_transaction_user
        FOREIGN KEY (user_id) REFERENCES app_user(id),
    CONSTRAINT fk_transaction_account
        FOREIGN KEY (account_id) REFERENCES account(id),
    CONSTRAINT uq_transaction_dedupe
        UNIQUE (account_id, dedupe_hash),
    CONSTRAINT chk_transaction_source
        CHECK (source_type IN ('CSV', 'PDF', 'DEMO'))
);

CREATE INDEX idx_transaction_user_date
    ON ledger_transaction(user_id, transaction_date);

CREATE INDEX idx_transaction_account_date
    ON ledger_transaction(account_id, transaction_date);

CREATE INDEX idx_transaction_description
    ON ledger_transaction(user_id, normalized_description);

CREATE INDEX idx_transaction_category
    ON ledger_transaction(user_id, category);

CREATE TABLE import_batch (
    id VARCHAR(36) PRIMARY KEY,
    user_id VARCHAR(36) NOT NULL,
    account_id VARCHAR(36) NOT NULL,
    source_type VARCHAR(20) NOT NULL,
    total_rows INTEGER NOT NULL,
    imported_rows INTEGER NOT NULL,
    duplicate_rows INTEGER NOT NULL,
    error_rows INTEGER NOT NULL,
    created_at TIMESTAMP NOT NULL,
    CONSTRAINT fk_import_user
        FOREIGN KEY (user_id) REFERENCES app_user(id),
    CONSTRAINT fk_import_account
        FOREIGN KEY (account_id) REFERENCES account(id)
);

CREATE INDEX idx_import_user_date
    ON import_batch(user_id, created_at);