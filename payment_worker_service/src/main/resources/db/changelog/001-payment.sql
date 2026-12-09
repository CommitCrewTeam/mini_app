--liquibase formatted sql
--changeset codex:001-payment_attempt
CREATE TABLE payment_attempt (
 id varchar(64) PRIMARY KEY,
 saga_step_fail text[] NOT NULL DEFAULT '{}'::text[] CHECK (array_position(saga_step_fail, NULL) IS NULL AND saga_step_fail <@ ARRAY['PAYMENT','SHIPPING']::text[]),
 source_account bigint NOT NULL,
 amount bigint NOT NULL CHECK (amount > 0),
 currency varchar(3) NOT NULL,
 status varchar(32) NOT NULL,
 hold_id varchar(64),
 ledger_txn_id varchar(64),
 version bigint NOT NULL DEFAULT 0,
 next_check_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
 created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
 updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_payment_attempt_pending ON payment_attempt(updated_at) WHERE status NOT IN ('SUCCEEDED','REVERSED','REFUNDED','FAILED');
CREATE INDEX idx_payment_attempt_due ON payment_attempt(next_check_at) WHERE status NOT IN ('SUCCEEDED','REVERSED','REFUNDED','FAILED');

CREATE TABLE payment_worker_outbox (
    id varchar(64) PRIMARY KEY,
    aggregate_id varchar(64) NOT NULL,
    aggregate_type varchar(100) NOT NULL,
    topic varchar(255) NOT NULL,
    message_key varchar(255) NOT NULL,
    event_type varchar(100) NOT NULL,
    payload text NOT NULL,
    saga_version bigint NOT NULL DEFAULT 0,
    UNIQUE (aggregate_id, saga_version),
    status varchar(20) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'PUBLISHED')),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    published_at timestamptz,
    attempts integer NOT NULL DEFAULT 0,
    next_attempt_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_error text,
    CHECK ((status = 'PENDING' AND published_at IS NULL)
        OR (status = 'PUBLISHED' AND published_at IS NOT NULL))
);
CREATE INDEX idx_payment_worker_outbox_pending ON payment_worker_outbox(next_attempt_at, created_at) WHERE status = 'PENDING';

CREATE TABLE inbox (
 consumer varchar(100) NOT NULL,
 event_id uuid NOT NULL,
 processed_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
 PRIMARY KEY (consumer, event_id)
);
