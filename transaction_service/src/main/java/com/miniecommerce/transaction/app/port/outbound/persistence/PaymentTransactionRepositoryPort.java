package com.miniecommerce.transaction.app.port.outbound.persistence;

import com.miniecommerce.transaction.domain.PaymentTransactionPojo.*;
import com.miniecommerce.transaction.domain.PaymentTransactionRecord;
import reactor.core.publisher.*;

public interface PaymentTransactionRepositoryPort {
    Mono<PaymentTransactionRecord> requestSettlement(String id, PaymentStatus pending);

    Mono<PaymentTransactionRecord> createIfAbsent(PaymentCommand command, PaymentStatus initial);

    Mono<PaymentTransactionRecord> findByOrderId(String id);

    Mono<Void> updatePaymentState(String id, PaymentStatus status, String holdId, String ledgerTxnId);
}
