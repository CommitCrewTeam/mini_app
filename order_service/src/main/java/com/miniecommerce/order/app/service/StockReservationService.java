package com.miniecommerce.order.app.service;

import com.miniecommerce.order.app.port.outbound.persistence.InboxPort;
import com.miniecommerce.order.app.command.HandleStockReservationCommand;
import com.miniecommerce.order.app.command.HandleStockReservationCommand.Outcome;
import com.miniecommerce.order.app.port.inbound.HandleStockReservationUseCase;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

@Service
public class StockReservationService implements HandleStockReservationUseCase {
  private final OrderPaymentTrackingService service;
  private final InboxPort inbox;
  private final TransactionalOperator transactions;

  public StockReservationService(
      OrderPaymentTrackingService service, InboxPort inbox,
      TransactionalOperator transactions) {
    this.service = service;
    this.inbox = inbox;
    this.transactions = transactions;
  }

  @Override
  public Mono<Void> handle(HandleStockReservationCommand cmd) {
    // 1. Insert inbox; duplicates must not run business logic again.
    return inbox.insertIfAbsent("order.stock-reserved", cmd.messageId())
        .flatMap(inserted -> {
          if (!inserted) return Mono.<Void>empty();
          // 2. Handle the reservation result in the same transaction.
          if (cmd.outcome() == Outcome.REJECTED) {
            return service.cancelOrderAfterStockRejection(cmd.orderId());
          }
          return service.createPaymentAfterStockReservation(cmd.orderId());
        })
        .as(transactions::transactional);
  }
}
