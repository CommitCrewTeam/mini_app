--liquibase formatted sql
--changeset codex:004-stock-reservation
CREATE TABLE stock_reservation (
    order_id varchar(64) PRIMARY KEY,
    message_id varchar(64) NOT NULL UNIQUE,
    fingerprint varchar(64) NOT NULL,
    status varchar(16) NOT NULL CHECK (status IN ('PROCESSING', 'RESERVED', 'REJECTED', 'COMMITTED', 'RELEASED')),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE stock_reservation_item (
    order_id varchar(64) NOT NULL REFERENCES stock_reservation(order_id),
    phone_id bigint NOT NULL REFERENCES phone(id),
    quantity integer NOT NULL CHECK (quantity > 0),
    PRIMARY KEY(order_id, phone_id)
);
