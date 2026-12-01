package com.miniecommerce.common.payment;
public record LedgerReply(String holdId, String status, String ledgerTxnId) {}
