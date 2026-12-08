--liquibase formatted sql
--changeset codex:003-order-batch-import
CREATE TABLE order_batch_import (
  id bigserial PRIMARY KEY,
  name varchar(255),
  status varchar(32) NOT NULL,
  error text,
  created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE order_batch_draft (
  id bigserial PRIMARY KEY,
  batch_id bigint NOT NULL REFERENCES order_batch_import(id),
  row_number bigint NOT NULL,
  saga_step_fail text[] NOT NULL DEFAULT '{}'::text[] CHECK (array_position(saga_step_fail, NULL) IS NULL AND saga_step_fail <@ ARRAY['PAYMENT','SHIPPING']::text[]),
  account_id bigint NOT NULL,
  product_id varchar(36) NOT NULL,
  quantity int NOT NULL CHECK (quantity > 0),
  unit_price bigint NOT NULL CHECK (unit_price >= 0),
  shipping_fee bigint NOT NULL CHECK (shipping_fee >= 0),
  order_id bigint,
  status varchar(32) NOT NULL,
  error text,
  created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uq_order_batch_draft_row UNIQUE (batch_id, row_number)
);
CREATE INDEX idx_order_batch_draft_batch ON order_batch_draft(batch_id);

ALTER TABLE orders ADD COLUMN batch_id bigint;
ALTER TABLE orders ADD CONSTRAINT fk_orders_batch
  FOREIGN KEY (batch_id) REFERENCES order_batch_import(id);
CREATE INDEX idx_orders_batch_id ON orders(batch_id) WHERE batch_id IS NOT NULL;

ALTER TABLE orders ADD CONSTRAINT ck_orders_saga_step_fail CHECK (array_position(saga_step_fail, NULL) IS NULL AND saga_step_fail <@ ARRAY['PAYMENT','SHIPPING']::text[]);
