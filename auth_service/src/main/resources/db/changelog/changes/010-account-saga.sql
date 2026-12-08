--liquibase formatted sql
--changeset codex:010-account-saga
ALTER TABLE account_balance ADD CONSTRAINT ck_account_balance_held CHECK (held_amount >= 0 AND balance >= held_amount);
CREATE TABLE account_inbox (
    message_id varchar(64) PRIMARY KEY,
    operation_key varchar(100) NOT NULL UNIQUE,
    fingerprint text NOT NULL,
    response text,
    processed_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE ledger_hold (
    id varchar(64) PRIMARY KEY,
    reference_id varchar(64) NOT NULL UNIQUE,
    account_id bigint NOT NULL,
    settlement_account bigint NOT NULL,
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
-- Journal and balances are committed together in the auth database.
CREATE TABLE ledger_transaction (
    id bigserial PRIMARY KEY,
    transaction_id uuid NOT NULL,
    account_id bigint NOT NULL,
    direction varchar(6) NOT NULL CHECK (direction IN ('DEBIT','CREDIT')),
    amount bigint NOT NULL CHECK (amount > 0),
    currency varchar(3) NOT NULL,
    balance_after bigint NOT NULL,
    type varchar(30) NOT NULL,
    idempotency_key varchar(100) NOT NULL,
    reference_id varchar(100),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (idempotency_key,account_id)
);
CREATE INDEX idx_ledger_transaction_account ON ledger_transaction(account_id,created_at);
CREATE INDEX idx_ledger_transaction_txn ON ledger_transaction(transaction_id);
INSERT INTO permissions (id,code,name,active,created_at,updated_at)
VALUES ('110','ledger.write','Execute ledger operations',true,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP);
INSERT INTO roles (id,code,name,active,created_at,updated_at)
VALUES ('111','ROLE_TRANSACTION_SERVICE','Transaction service',true,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP);
INSERT INTO role_permissions (role_id,permission_id)
VALUES ('111','110');

-- Explicit seed IDs must not collide with subsequent generated IDs.
SELECT setval(pg_get_serial_sequence('auth_accounts', 'id'), COALESCE(MAX(id), 1), MAX(id) IS NOT NULL) FROM auth_accounts;
SELECT setval(pg_get_serial_sequence('roles', 'id'), COALESCE(MAX(id), 1), MAX(id) IS NOT NULL) FROM roles;
SELECT setval(pg_get_serial_sequence('permissions', 'id'), COALESCE(MAX(id), 1), MAX(id) IS NOT NULL) FROM permissions;
