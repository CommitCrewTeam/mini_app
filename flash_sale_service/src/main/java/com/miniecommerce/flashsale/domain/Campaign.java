package com.miniecommerce.flashsale.domain;

import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;
import java.time.Instant;
import java.util.UUID;

/** Immutable after publication so every reservation uses the advertised price. */
public record Campaign(UUID id, long phoneId, long unitPrice, int quota, int perCustomerLimit,
                       Instant startsAt, Instant endsAt) {
    public Campaign {
        if (id == null || phoneId <= 0 || unitPrice <= 0 || quota <= 0 || perCustomerLimit <= 0
                || perCustomerLimit > quota || startsAt == null || endsAt == null || !endsAt.isAfter(startsAt)) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Invalid campaign");
        }
        try {
            Math.multiplyExact(unitPrice, (long) perCustomerLimit);
        } catch (ArithmeticException error) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Campaign amount exceeds supported range");
        }
    }

    public void checkAvailability(Instant now, int quantity, long used, long customerUsed) {
        if (now.isBefore(startsAt) || !now.isBefore(endsAt)) {
            throw new AppException(ErrorCode.CONFLICT, "Campaign is not open");
        }
        if (quantity <= 0) throw new AppException(ErrorCode.BAD_REQUEST, "Quantity must be positive");
        if (quantity > quota - used || quantity > perCustomerLimit - customerUsed) {
            throw new AppException(ErrorCode.CONFLICT, "Campaign quota or customer limit reached");
        }
    }
}
