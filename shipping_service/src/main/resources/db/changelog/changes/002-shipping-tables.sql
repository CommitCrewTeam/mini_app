--liquibase formatted sql
--changeset codex:002-shipping-tables
CREATE TABLE shipments (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL,
    status VARCHAR(32) NOT NULL CHECK (status IN ('PENDING', 'SHIPPING', 'DELIVERED', 'CANCELLED', 'FAILED')),
    shipping_method_code VARCHAR(64),
    tracking_number VARCHAR(128),
    note TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_shipments_order_id ON shipments(order_id);

CREATE TABLE inbox (
    consumer VARCHAR(100) NOT NULL,
    event_id BIGINT NOT NULL,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (consumer, event_id)
);

COMMENT ON TABLE inbox IS 'Inbox deduplication for shipping_service consumers; one row per (consumer,event_id) per processed message.';

CREATE TABLE shipping_outbox (
    id VARCHAR(64) PRIMARY KEY,
    aggregate_id VARCHAR(64) NOT NULL,
    aggregate_type VARCHAR(100) NOT NULL,
    topic VARCHAR(255) NOT NULL,
    message_key VARCHAR(255) NOT NULL,
    event_type VARCHAR(100) NOT NULL,
    payload TEXT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'PUBLISHED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    published_at TIMESTAMPTZ,
    attempts INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_error TEXT,
    CHECK ((status = 'PENDING' AND published_at IS NULL)
        OR (status = 'PUBLISHED' AND published_at IS NOT NULL))
);
CREATE INDEX idx_shipping_outbox_pending ON shipping_outbox(next_attempt_at, created_at) WHERE status = 'PENDING';

COMMENT ON TABLE shipping_outbox IS 'Transactional outbox for shipping_service Kafka messages.';
