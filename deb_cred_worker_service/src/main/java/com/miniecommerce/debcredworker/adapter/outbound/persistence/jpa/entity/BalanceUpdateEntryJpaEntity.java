package com.miniecommerce.debcredworker.adapter.outbound.persistence.jpa.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Read/update view of the coordinator's balance_update_entry rows in the shared database. Only the
 * columns the worker needs are mapped; writes go through guarded native queries.
 */
@Entity
@Table(name = "balance_update_entry")
public class BalanceUpdateEntryJpaEntity {

    @Id
    public Long id;

    @Column(name = "import_id", nullable = false)
    public Long importId;

    @Column(name = "account_id")
    public Long accountId;

    public String direction;

    public Long amount;

    public String currency;

    public String status;

    @Column(name = "error_message")
    public String errorMessage;
}
