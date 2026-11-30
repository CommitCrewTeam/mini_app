package com.miniecommerce.auth.adapter.outbound.persistence;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.miniecommerce.auth.domain.enums.LedgerDirection;
import com.miniecommerce.auth.domain.enums.LedgerTransactionType;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;

/**
 * One leg of a double-entry transaction. Rows are append-only: never update or delete them, write a
 * reversal row instead. All legs sharing a {@code transactionId} must have equal total DEBIT and
 * CREDIT.
 */
@Entity
@Table(name = "ledger_transaction")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@ToString(onlyExplicitlyIncluded = true)
public class LedgerTransactionEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @EqualsAndHashCode.Include
  @ToString.Include
  @Column(name = "id", nullable = false, updatable = false)
  private Long id;

  /** Groups the legs of the same transaction. */
  @ToString.Include
  @Column(name = "transaction_id", nullable = false, updatable = false)
  private UUID transactionId;

  @ToString.Include
  @Column(name = "account_id", nullable = false, updatable = false)
  private UUID accountId;

  @Enumerated(EnumType.STRING)
  @Column(name = "direction", nullable = false, length = 6, updatable = false)
  private LedgerDirection direction;

  /**
   * Always positive; {@code direction} decides whether it adds to or subtracts from the balance.
   */
  @ToString.Include
  @Column(name = "amount", nullable = false, updatable = false)
  private long amount;

  @JdbcTypeCode(SqlTypes.CHAR)
  @Column(name = "currency", nullable = false, length = 3, updatable = false)
  private String currency;

  /** Balance of the account after this leg was booked, used for audit and reconciliation. */
  @ToString.Include
  @Column(name = "balance_after", nullable = false, updatable = false)
  private long balanceAfter;

  @Enumerated(EnumType.STRING)
  @ToString.Include
  @Column(name = "type", nullable = false, length = 30, updatable = false)
  private LedgerTransactionType type;

  /** Prevents retries from booking the same transaction twice. */
  @Column(name = "idempotency_key", length = 100, updatable = false)
  private String idempotencyKey;

  /** Transaction/Payment identifier from the source system. */
  @Column(name = "reference_id", length = 100, updatable = false)
  private String referenceId;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @PrePersist
  void prePersist() {
    createdAt = Instant.now();
  }
}
