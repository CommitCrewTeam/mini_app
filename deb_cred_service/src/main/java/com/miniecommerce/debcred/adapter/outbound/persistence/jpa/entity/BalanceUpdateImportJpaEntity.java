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
@Table(name = "balance_update_import")
public class BalanceUpdateImportJpaEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(name = "upload_file_name")
    public String uploadFileName;

    @Column(nullable = false)
    public String status;

    @Column(name = "total_count", nullable = false)
    public long totalCount;

    @Column(name = "valid_count", nullable = false)
    public long validCount;

    @Column(name = "warning_count", nullable = false)
    public long warningCount;

    @Column(name = "invalid_count", nullable = false)
    public long invalidCount;

    public String error;

    @Version
    @Column(nullable = false)
    public Long version;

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
