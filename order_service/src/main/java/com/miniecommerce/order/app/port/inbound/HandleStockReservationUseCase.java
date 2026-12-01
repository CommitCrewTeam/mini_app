package com.miniecommerce.order.app.port.inbound;

import com.miniecommerce.order.app.command.HandleStockReservationCommand;
import reactor.core.publisher.Mono;

public interface HandleStockReservationUseCase {
  Mono<Void> handle(HandleStockReservationCommand command);
}
