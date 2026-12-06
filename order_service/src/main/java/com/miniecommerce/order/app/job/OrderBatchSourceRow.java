package com.miniecommerce.order.app.job;

public record OrderBatchSourceRow(
        long rowNumber,
        String accountId,
        String productId,
        String quantity,
        String unitPrice,
        String shippingFee,
        String errorMessage) {
}
