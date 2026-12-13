package com.miniecommerce.order.app.command;

import java.util.List;

public record PreviewOrderCommand(Long customerId,
        List<Item> items) {

    public record Item(String productId,
            int quantity,
            long unitPrice) {
    }
}