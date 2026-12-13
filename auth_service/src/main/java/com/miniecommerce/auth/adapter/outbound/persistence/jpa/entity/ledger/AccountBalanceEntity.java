package com.miniecommerce.auth.adapter.outbound.persistence.jpa.entity.ledger;

import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;

/**
 * Authoritative account balance. Payment journal entries commit in the same auth DB transaction.
 */
@KeyTakeWay(type = KeyTakeWayType.PERSISTENCE, message = "Account balance is the money authority: balance is booked money, held_amount is reserved money, version is optimistic lock. Money changes (hold/post/release) commit in the same transaction as ledger_hold and account_inbox.")
@Entity
@Table(name = "account_balance")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@ToString(onlyExplicitlyIncluded = true)
public class AccountBalanceEntity {

    @Id
    @EqualsAndHashCode.Include
    @ToString.Include
    @Column(name = "account_id", nullable = false, updatable = false)
    private Long accountId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    /**
     * Booked balance in the smallest currency unit.
     */
    @ToString.Include
    @Column(name = "balance", nullable = false)
    private long balance;

    @Column(name = "held_amount", nullable = false)
    private long heldAmount;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    @PreUpdate
    void touch() {
        updatedAt = Instant.now();
    }
}
