package com.miniecommerce.transaction.app.port.outbound;
import com.miniecommerce.common.payment.*;
import reactor.core.publisher.Mono;
public interface LedgerPort {
 Mono<LedgerReply> hold(PaymentCommand command);
 Mono<LedgerReply> post(String reference, String holdId);
 Mono<LedgerReply> release(String reference, String holdId);
}
