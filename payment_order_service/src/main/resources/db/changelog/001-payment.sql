--liquibase formatted sql
--changeset codex:001-payment_order
CREATE TABLE payment_order (
 id bigint PRIMARY KEY,
 saga_step_fail text[] NOT NULL DEFAULT '{}'::text[] CHECK (array_position(saga_step_fail, NULL) IS NULL AND saga_step_fail <@ ARRAY['PAYMENT','SHIPPING']::text[]),
 source_account_id bigint NOT NULL,
 amount bigint NOT NULL CHECK (amount > 0),
 currency varchar(3) NOT NULL,
 status varchar(32) NOT NULL,
 saga_version bigint NOT NULL DEFAULT 0,
 saga_state varchar(32),
 hold_id varchar(64),
 ledger_txn_id varchar(64),
 created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
 updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_payment_order_pending ON payment_order(updated_at) WHERE status NOT IN ('SUCCEEDED','FAILED');

CREATE TABLE inbox (
    consumer varchar(100) NOT NULL,
    event_id bigint NOT NULL,
    processed_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (consumer, event_id)
);

COMMENT ON TABLE inbox IS 'Consumer deduplication; inserted in the same transaction as payment_order before acknowledging Kafka.';
COMMENT ON COLUMN inbox.event_id IS 'Deterministic business idempotency key (e.g. orderId).';

CREATE TABLE IF NOT EXISTS payment_methods (
    id bigserial PRIMARY KEY,
    code varchar(50) NOT NULL UNIQUE,
    name varchar(255) NOT NULL,
    is_active boolean NOT NULL DEFAULT true
);

CREATE TABLE payment_order_outbox (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    aggregate_id bigint NOT NULL,
    aggregate_type varchar(100) NOT NULL,
    topic varchar(255) NOT NULL,
    message_key varchar(255) NOT NULL,
    event_type varchar(100) NOT NULL,
    payload text NOT NULL,
    UNIQUE (aggregate_id, event_type),
    status varchar(20) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'PUBLISHED')),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    published_at timestamptz,
    attempts integer NOT NULL DEFAULT 0,
    next_attempt_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_error text,
    CHECK ((status = 'PENDING' AND published_at IS NULL)
        OR (status = 'PUBLISHED' AND published_at IS NOT NULL))
);
CREATE INDEX idx_payment_order_outbox_pending ON payment_order_outbox(next_attempt_at, created_at) WHERE status = 'PENDING';

COMMENT ON TABLE payment_order_outbox IS 'Worker command intent, committed atomically with inbox and payment_order; relay delivery is at least once.';
