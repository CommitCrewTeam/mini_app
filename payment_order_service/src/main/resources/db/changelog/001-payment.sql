--liquibase formatted sql
--changeset codex:001-payment_order
CREATE TABLE payment_order (
 id varchar(64) PRIMARY KEY,
 source_account uuid NOT NULL,
 amount bigint NOT NULL CHECK (amount > 0),
 currency varchar(3) NOT NULL,
 status varchar(32) NOT NULL,
 hold_id varchar(64),
 ledger_txn_id varchar(64),
 created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
 updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_payment_order_pending ON payment_order(updated_at) WHERE status NOT IN ('SUCCEEDED','FAILED');

CREATE TABLE IF NOT EXISTS payment_methods (
    id bigserial PRIMARY KEY,
    code varchar(50) NOT NULL UNIQUE,
    name varchar(255) NOT NULL,
    is_active boolean NOT NULL DEFAULT true
);
