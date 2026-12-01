--liquibase formatted sql
--changeset codex:010-account-saga
ALTER TABLE account_balance ADD CONSTRAINT ck_account_balance_held CHECK (held_amount >= 0 AND balance >= held_amount);
CREATE TABLE account_hold (
    id varchar(64) PRIMARY KEY,
    reference_id varchar(64) NOT NULL UNIQUE,
    account_id uuid NOT NULL,
    settlement_account uuid NOT NULL,
    amount bigint NOT NULL CHECK (amount > 0),
    currency varchar(3) NOT NULL,
    status varchar(16) NOT NULL CHECK (status IN ('PENDING','HELD','REJECTED','POSTED','RELEASED')),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
-- Holds may record rejected requests for nonexistent accounts, hence no account FK here.
CREATE TABLE account_inbox (
    message_id varchar(64) PRIMARY KEY,
    operation_key varchar(100) NOT NULL UNIQUE,
    fingerprint text NOT NULL,
    processed_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE account_outbox (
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
CREATE INDEX idx_account_outbox_pending ON account_outbox(next_attempt_at,created_at) WHERE published_at IS NULL;
INSERT INTO permissions (id,code,name,active,created_at,updated_at)
VALUES ('00000000-0000-0000-0000-000000000110','ledger.write','Execute ledger operations',true,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP);
INSERT INTO roles (id,code,name,active,created_at,updated_at)
VALUES ('00000000-0000-0000-0000-000000000111','ROLE_TRANSACTION_SERVICE','Transaction service',true,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP);
INSERT INTO role_permissions (role_id,permission_id)
VALUES ('00000000-0000-0000-0000-000000000111','00000000-0000-0000-0000-000000000110');
