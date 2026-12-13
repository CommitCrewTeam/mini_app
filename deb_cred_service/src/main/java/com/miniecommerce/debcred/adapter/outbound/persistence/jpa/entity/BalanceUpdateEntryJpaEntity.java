package com.miniecommerce.debcred.adapter.outbound.persistence.jpa.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.OffsetDateTime;

@Entity
@Table(name = "balance_update_entry")
public class BalanceUpdateEntryJpaEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Version
    @Column(nullable = false)
    public Long version;

    @Column(name = "import_id", nullable = false)
    public Long importId;

    @Column(name = "row_number", nullable = false)
    public long rowNumber;

    @Column(name = "account_id")
    public Long accountId;

    public String direction;

    public Long amount;

    public String currency;

    @Column(name = "fake_key", length = 64)
    public String fakeKey;

    @Column(name = "match_version")
    public Long matchVersion;

    @Column(nullable = false)
    public String status;

    @Column(name = "error_message")
    public String errorMessage;

    @Column(name = "created_at", nullable = false)
    public OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    public OffsetDateTime updatedAt;

    @PrePersist
    void onCreate() {
        OffsetDateTime now = OffsetDateTime.now();
        if (createdAt == null) {
            createdAt = now;
        }
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
