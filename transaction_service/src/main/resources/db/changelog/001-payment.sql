--liquibase formatted sql
--changeset codex:001-payment_transaction
CREATE TABLE payment_transaction (
 id varchar(64) PRIMARY KEY,
 source_account bigint NOT NULL,
 settlement_account bigint NOT NULL,
 amount bigint NOT NULL CHECK (amount > 0),
 currency varchar(3) NOT NULL,
 status varchar(32) NOT NULL,
 hold_id varchar(64),
 ledger_txn_id varchar(64),
 created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
 updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_payment_transaction_pending ON payment_transaction(updated_at) WHERE status NOT IN ('SUCCEEDED','FAILED');
