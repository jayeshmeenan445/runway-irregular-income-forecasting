CREATE TABLE income_stream_proposal (
    id VARCHAR(36) PRIMARY KEY,
    account_id VARCHAR(36) NOT NULL,
    user_id VARCHAR(36) NOT NULL,

    normalized_payer VARCHAR(255) NOT NULL,

    confidence_score INTEGER NOT NULL,
    match_reason VARCHAR(255) NOT NULL,

    cadence_days INTEGER NOT NULL,
    mean_amount_minor BIGINT NOT NULL,
    coefficient_variation DECIMAL(12,6) NOT NULL,
    mean_lateness_days DECIMAL(10,3) NOT NULL,
    reliability_score INTEGER NOT NULL,
    occurrences INTEGER NOT NULL,
    expected_next_date DATE,

    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',

    computed_at TIMESTAMP NOT NULL,

    CONSTRAINT fk_income_proposal_account
        FOREIGN KEY (account_id, user_id)
        REFERENCES account(id, user_id),

    CONSTRAINT ck_income_proposal_confidence
        CHECK (confidence_score BETWEEN 0 AND 100),

    CONSTRAINT ck_income_proposal_reliability
        CHECK (reliability_score BETWEEN 0 AND 100),

    CONSTRAINT ck_income_proposal_status
        CHECK (status IN ('PENDING', 'ACCEPTED', 'REJECTED')),

    CONSTRAINT uq_income_proposal_group
        UNIQUE (account_id, user_id, normalized_payer)
);

CREATE INDEX idx_income_proposal_owner_status
    ON income_stream_proposal(user_id, account_id, status);