package com.miniecommerce.debcredworker.adapter.outbound.persistence.jpa.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.OffsetDateTime;

@Entity
@Table(name = "balance_update_attempt")
public class AdjustmentAttemptJpaEntity {

    @Id
    @Column(name = "entry_id", nullable = false)
    public Long entryId;

    @Version
    @Column(nullable = false)
    public Long version;

    @Column(name = "message_id", nullable = false)
    public String messageId;

    @Column(name = "import_id", nullable = false)
    public Long importId;

    @Column(name = "account_id", nullable = false)
    public Long accountId;

    @Column(nullable = false)
    public String direction;

    @Column(nullable = false)
    public Long amount;

    @Column(nullable = false)
    public String currency;

    @Column(nullable = false)
    public String status;

    @Column(name = "failure_code")
    public String failureCode;

    @Column(name = "balance_after")
    public Long balanceAfter;

    @Column(name = "created_at", nullable = false)
    public OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    public OffsetDateTime updatedAt;
}
