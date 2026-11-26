-- PostgreSQL reference schema for the wallet/ledger core.
-- All wallet and ledger amounts are integer minor units: cents for USD/CNY,
-- yen for JPY, fils for KWD. Do not use floating-point column types.

CREATE TABLE IF NOT EXISTS accounts (
    id                       VARCHAR(96) PRIMARY KEY,
    currency_code            CHAR(3) NOT NULL,
    account_type             VARCHAR(16) NOT NULL,
    balance_minor            BIGINT NOT NULL DEFAULT 0,
    version                  BIGINT NOT NULL DEFAULT 0,
    negative_balance_allowed BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT accounts_nonnegative_balance
        CHECK (negative_balance_allowed OR balance_minor >= 0)
);

CREATE TABLE IF NOT EXISTS idempotency_records (
    idempotency_key  VARCHAR(128) PRIMARY KEY,
    request_hash     CHAR(64) NOT NULL,
    journal_id       VARCHAR(64) NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS journals (
    journal_id       VARCHAR(64) PRIMARY KEY,
    idempotency_key  VARCHAR(128) NOT NULL UNIQUE,
    reference        VARCHAR(255),
    posted_at        TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS ledger_entries (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    journal_id      VARCHAR(64) NOT NULL REFERENCES journals(journal_id),
    account_id      VARCHAR(96) NOT NULL REFERENCES accounts(id),
    currency_code   CHAR(3) NOT NULL,
    debit_minor     BIGINT NOT NULL DEFAULT 0,
    credit_minor    BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT entry_one_side_positive CHECK (
        debit_minor >= 0 AND credit_minor >= 0
        AND ((debit_minor > 0 AND credit_minor = 0)
          OR (debit_minor = 0 AND credit_minor > 0))
    )
);

CREATE INDEX IF NOT EXISTS idx_ledger_entries_account ON ledger_entries(account_id);
CREATE INDEX IF NOT EXISTS idx_ledger_entries_journal ON ledger_entries(journal_id);

-- One row per FX quote/execution. Numerator/denominator preserve the exact
-- fractional-minor residual; posted_adjustment_minor is the whole minor unit
-- actually posted to rounding P&L.
CREATE TABLE IF NOT EXISTS rounding_audit (
    id                                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    idempotency_key                   VARCHAR(128) NOT NULL,
    user_id                           VARCHAR(64) NOT NULL,
    source_currency                   CHAR(3) NOT NULL,
    target_currency                   CHAR(3) NOT NULL,
    source_amount_minor               BIGINT NOT NULL,
    target_amount_minor               BIGINT NOT NULL,
    exact_source_num                  NUMERIC(78, 0) NOT NULL,
    exact_source_den                  NUMERIC(78, 0) NOT NULL,
    exact_target_num                  NUMERIC(78, 0) NOT NULL,
    exact_target_den                  NUMERIC(78, 0) NOT NULL,
    rounding_mode                     VARCHAR(32) NOT NULL,
    posted_adjustment_minor           BIGINT NOT NULL,
    adjustment_type                   VARCHAR(40) NOT NULL,
    exact_residual_num                NUMERIC(78, 0) NOT NULL,
    exact_residual_den                NUMERIC(78, 0) NOT NULL,
    purpose                           VARCHAR(24) NOT NULL,
    created_at                        TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_rounding_audit_user_time
    ON rounding_audit(user_id, created_at);

-- Strict balance update under high concurrency. Either lock first:
--   SELECT balance_minor, version FROM accounts WHERE id = ? FOR UPDATE;
-- or use the optimistic conditional update and check affected rows = 1:
--
-- UPDATE accounts
--    SET balance_minor = balance_minor + :delta,
--        version = version + 1
--  WHERE id = :id
--    AND version = :expectedVersion
--    AND (:negativeAllowed OR balance_minor + :delta >= 0);
--
-- The idempotency row, journal, entries, balance updates, and rounding audit
-- must commit in one database transaction.
