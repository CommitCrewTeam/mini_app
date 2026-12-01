package com.miniecommerce.common.payment;

public record AccountReply(String messageId, String commandId, String operationKey,
        String holdId, String action, boolean succeeded, String failureCode,
        Long sourceBalance, Long settlementBalance, int schemaVersion) {}
