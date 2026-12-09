package com.miniecommerce.auth.adapter.outbound.persistence.jpa.entity.ledger;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "account_inbox")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AccountInboxEntity {

  @Id
  @Column(name = "message_id", nullable = false, length = 64)
  private String messageId;

  @Column(name = "operation_key", nullable = false, unique = true, length = 100)
  private String operationKey;

  @Column(name = "fingerprint", nullable = false, columnDefinition = "text")
  private String fingerprint;

  @Column(name = "response", columnDefinition = "text")
  private String response;

  @Column(name = "processed_at", nullable = false)
  private Instant processedAt;

  @PrePersist
  void touch() {
    if (processedAt == null) {
      processedAt = Instant.now();
    }
  }
}
