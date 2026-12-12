--liquibase formatted sql
--changeset codex:001-balance-update

CREATE TABLE balance_update_import (
    id bigserial PRIMARY KEY,
    upload_file_name varchar(255),
    status varchar(32) NOT NULL,
    total_count bigint NOT NULL DEFAULT 0,
    valid_count bigint NOT NULL DEFAULT 0,
    warning_count bigint NOT NULL DEFAULT 0,
    invalid_count bigint NOT NULL DEFAULT 0,
    error text,
    version bigint NOT NULL DEFAULT 0,
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_balance_update_import_status ON balance_update_import(status, created_at);

CREATE TABLE balance_update_entry (
    id bigserial PRIMARY KEY,
    version bigint NOT NULL DEFAULT 0,
    import_id bigint NOT NULL REFERENCES balance_update_import(id),
    row_number bigint NOT NULL,
    account_id bigint,
    direction varchar(6),
    amount bigint,
    currency varchar(3),
    -- Demo column: a fake key derived from the row content. The validation job checks the whole
    -- file for duplicate keys chunk by chunk against the DB. No unique constraint on purpose:
    -- rows are inserted before validation, so duplicate rows must stay insertable and are then
    -- marked INVALID by the job instead of failing the upload.
    fake_key varchar(64),
    -- account_balance.version observed when the file was uploaded; approval compares live value
    -- against this baseline and warns when it moved in the meantime.
    match_version bigint,
    status varchar(20) NOT NULL,
    error_message text,
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (import_id, row_number)
);
CREATE INDEX idx_balance_update_entry_import ON balance_update_entry(import_id, status, id);
CREATE INDEX idx_balance_update_entry_fake_key ON balance_update_entry(import_id, fake_key);

-- Worker attempt ledger. Lives in the same DB as the import tables on purpose: both services
-- share one database, the worker reads QUEUED entries and writes its attempts here.
CREATE TABLE balance_update_attempt (
    entry_id bigint PRIMARY KEY,
    version bigint NOT NULL DEFAULT 0,
    message_id varchar(64) NOT NULL,
    import_id bigint NOT NULL,
    account_id bigint NOT NULL,
    direction varchar(6) NOT NULL,
    amount bigint NOT NULL,
    currency varchar(3) NOT NULL,
    status varchar(20) NOT NULL DEFAULT 'PENDING',
    failure_code varchar(200),
    balance_after bigint,
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_balance_update_attempt_import ON balance_update_attempt(import_id, entry_id);
