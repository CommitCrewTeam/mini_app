package com.miniecommerce.order.app.job;

public record OrderBatchSourceRow(
        long rowNumber,
        String accountId,
        String productId,
        String quantity,
        String unitPrice,
        String shippingFee,
        String sagaStepFail,
        String errorMessage) {

    /**
     * A blank physical line in the CSV; it is not an order row.
     */
    public boolean isBlank() {
        return errorMessage == null
                && accountId == null
                && productId == null
                && quantity == null
                && unitPrice == null
                && shippingFee == null
                && sagaStepFail == null;
    }
}
