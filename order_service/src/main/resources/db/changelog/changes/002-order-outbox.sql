--liquibase formatted sql
--changeset codex:002-order-outbox
CREATE TABLE order_outbox (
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
CREATE INDEX idx_order_outbox_pending ON order_outbox(next_attempt_at, created_at) WHERE published_at IS NULL;
