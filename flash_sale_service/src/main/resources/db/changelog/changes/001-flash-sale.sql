--liquibase formatted sql
--changeset flash-sale:001
CREATE TABLE flash_campaign (
    id uuid PRIMARY KEY,
    phone_id bigint NOT NULL CHECK (phone_id > 0),
    unit_price bigint NOT NULL CHECK (unit_price > 0),
    quota integer NOT NULL CHECK (quota > 0),
    per_customer_limit integer NOT NULL CHECK (per_customer_limit > 0 AND per_customer_limit <= quota),
    starts_at timestamptz NOT NULL,
    ends_at timestamptz NOT NULL CHECK (ends_at > starts_at)
);
CREATE TABLE flash_reservation (
    id uuid PRIMARY KEY,
    campaign_id uuid NOT NULL REFERENCES flash_campaign(id),
    customer_id bigint NOT NULL CHECK (customer_id > 0),
    request_key varchar(64) NOT NULL,
    phone_id bigint NOT NULL CHECK (phone_id > 0),
    quantity integer NOT NULL CHECK (quantity > 0),
    unit_price bigint NOT NULL CHECK (unit_price > 0),
    status varchar(16) NOT NULL CHECK (status IN ('HELD','PROCESSING','COMMITTED','RELEASED')),
    order_id bigint,
    expires_at timestamptz NOT NULL,
    next_attempt_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_error varchar(1000),
    UNIQUE (customer_id, request_key),
    UNIQUE (order_id)
);
CREATE INDEX idx_flash_usage ON flash_reservation(campaign_id, customer_id) WHERE status <> 'RELEASED';
CREATE INDEX idx_flash_recovery ON flash_reservation(next_attempt_at, id) WHERE status IN ('HELD','PROCESSING');
