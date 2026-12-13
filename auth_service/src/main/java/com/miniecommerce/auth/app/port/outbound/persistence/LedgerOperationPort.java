package com.miniecommerce.auth.app.port.outbound.persistence;

public interface LedgerOperationPort {
    void record(String operationKey, String holdId, String messageId, String action, String status);
}
