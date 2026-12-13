package com.miniecommerce.auth.adapter.outbound.persistence.jpa.entity.ledger;

import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;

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

@KeyTakeWay(type = KeyTakeWayType.PERSISTENCE, message = "Account inbox stores the first response for a money operation. operation_key is stable (orderId:hold/post/release), so a retry returns the saved response instead of charging or releasing money twice.")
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
