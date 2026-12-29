package com.miniecommerce.flashsale.app.command;

import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;
import java.util.UUID;

public record BuyFlashSaleCommand(UUID campaignId, long customerId, int quantity, String requestKey) {
    public BuyFlashSaleCommand {
        if (campaignId == null || customerId <= 0 || quantity <= 0 || requestKey == null
                || requestKey.isBlank() || requestKey.length() > 64) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Invalid checkout or Idempotency-Key");
        }
        requestKey = requestKey.trim();
    }
}
