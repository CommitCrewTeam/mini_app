package com.miniecommerce.flashsale.domain;

import java.time.Instant;
import java.util.UUID;

public record Reservation(UUID id, UUID campaignId, long customerId, String requestKey,
                          long phoneId, int quantity, long unitPrice, Status status,
                          Long orderId, Instant expiresAt, String lastError) {
    public enum Status { HELD, PROCESSING, COMMITTED, RELEASED }

    public boolean terminal() {
        return status == Status.COMMITTED || status == Status.RELEASED;
    }

    public String orderKey() {
        return "flash:" + id;
    }
}
