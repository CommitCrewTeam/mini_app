--liquibase formatted sql
--changeset codex:001-payment_attempt
CREATE TABLE payment_attempt (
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
CREATE INDEX idx_payment_attempt_pending ON payment_attempt(updated_at) WHERE status NOT IN ('SUCCEEDED','FAILED');
