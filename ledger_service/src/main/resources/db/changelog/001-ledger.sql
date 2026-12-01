--liquibase formatted sql
--changeset codex:001-ledger
CREATE TABLE ledger_hold (
    id varchar(64) PRIMARY KEY,
    reference_id varchar(64) NOT NULL UNIQUE,
    account_id uuid NOT NULL,
    settlement_account uuid NOT NULL,
    amount bigint NOT NULL CHECK (amount > 0),
    currency varchar(3) NOT NULL,
    status varchar(32) NOT NULL CHECK (status IN ('HOLD_PENDING','HELD','REJECTED','POST_PENDING','POSTED','POST_REJECTED','RELEASE_PENDING','RELEASED','RELEASE_REJECTED')),
    ledger_txn_id uuid,
    failure_code varchar(100),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CHECK (account_id <> settlement_account)
);
CREATE TABLE ledger_operation (
    operation_key varchar(100) PRIMARY KEY,
    hold_id varchar(64) NOT NULL REFERENCES ledger_hold(id),
    message_id varchar(64) NOT NULL UNIQUE,
    action varchar(16) NOT NULL CHECK (action IN ('HOLD','POST','RELEASE')),
    status varchar(16) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','SUCCEEDED','REJECTED')),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (hold_id,action)
);
-- Account references are IDs, never foreign keys across service databases.
CREATE TABLE ledger_transaction (
    id bigserial PRIMARY KEY,
    transaction_id uuid NOT NULL,
    account_id uuid NOT NULL,
    direction varchar(6) NOT NULL CHECK (direction IN ('DEBIT','CREDIT')),
    amount bigint NOT NULL CHECK (amount > 0),
    currency char(3) NOT NULL,
    balance_after bigint NOT NULL,
    type varchar(30) NOT NULL,
    idempotency_key varchar(100) NOT NULL,
    reference_id varchar(100),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (idempotency_key,account_id)
);
CREATE INDEX idx_ledger_transaction_account ON ledger_transaction(account_id,created_at);
CREATE INDEX idx_ledger_transaction_txn ON ledger_transaction(transaction_id);
CREATE TABLE ledger_inbox (
    message_id varchar(64) PRIMARY KEY,
    operation_key varchar(100) NOT NULL UNIQUE,
    payload text NOT NULL,
    processed_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE ledger_outbox (
    id varchar(64) PRIMARY KEY,
    aggregate_id varchar(64) NOT NULL,
    topic varchar(255) NOT NULL,
    payload text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    published_at timestamptz,
    attempts integer NOT NULL DEFAULT 0,
    next_attempt_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_error text
);
CREATE INDEX idx_ledger_outbox_pending ON ledger_outbox(next_attempt_at,created_at) WHERE published_at IS NULL;
