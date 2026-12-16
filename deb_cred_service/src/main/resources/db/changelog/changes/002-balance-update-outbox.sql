--liquibase formatted sql
--changeset codex:002-balance-update-outbox

CREATE TABLE balance_update_outbox (
    entry_id bigint PRIMARY KEY REFERENCES balance_update_entry(id),
    topic varchar(255) NOT NULL,
    payload text NOT NULL,
    status varchar(16) NOT NULL DEFAULT 'PENDING',
    attempts integer NOT NULL DEFAULT 0,
    next_attempt_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_error text,
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    published_at timestamptz
);
CREATE INDEX idx_balance_update_outbox_pending
    ON balance_update_outbox(next_attempt_at, entry_id) WHERE status = 'PENDING';
