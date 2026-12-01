package com.miniecommerce.common.payment;

import java.util.UUID;

/** Opening balance recorded by the existing account import, published in the same DB transaction. */
public record AccountBalanceOpened(String messageId, UUID accountId, long balance,
        String currency, int schemaVersion) {}
