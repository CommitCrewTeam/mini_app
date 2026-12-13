package com.miniecommerce.order.app.command;

public record ListOrderBatchImportsCommand(int page,
        int size) {
    public ListOrderBatchImportsCommand {
        if (page < 0) page = 0;
        if (size < 1) size = 20;
        if (size > 100) size = 100;
    }
}
