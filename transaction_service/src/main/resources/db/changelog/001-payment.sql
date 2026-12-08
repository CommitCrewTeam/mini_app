--liquibase formatted sql
--changeset codex:001-payment_transaction
CREATE TABLE payment_transaction (
 id varchar(64) PRIMARY KEY,
 saga_step_fail text[] NOT NULL DEFAULT '{}'::text[] CHECK (array_position(saga_step_fail, NULL) IS NULL AND saga_step_fail <@ ARRAY['PAYMENT','SHIPPING']::text[]),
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
