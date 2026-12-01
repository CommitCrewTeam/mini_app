package com.miniecommerce.order.adapter.inbound.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.order.domain.event.StockReservedEvent;
import com.miniecommerce.order.app.command.HandleStockReservationCommand;
import com.miniecommerce.order.app.command.HandleStockReservationCommand.Outcome;
import com.miniecommerce.order.app.port.inbound.HandleStockReservationUseCase;
import java.util.UUID;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class StockReservedEventListener {
  private final ObjectMapper mapper;
  private final HandleStockReservationUseCase useCase;

  public StockReservedEventListener(
      ObjectMapper mapper, HandleStockReservationUseCase useCase) {
    this.mapper = mapper;
    this.useCase = useCase;
  }

  @KafkaListener(
      topics = "${app.kafka.topics.stock-reserved-event:inventory.reserve_stock.reply}",
      groupId = "${spring.kafka.consumer.group-id}")
  public void handleStockReservedEvent(String payload) throws Exception {
    StockReservedEvent reply = mapper.readValue(payload, StockReservedEvent.class);
    if (reply.schemaVersion() != 1)
      throw new IllegalArgumentException("Unsupported stock reserved event schema");
    Outcome outcome;
    if (StockReservedEvent.RESERVED.equals(reply.status())) {
      outcome = Outcome.RESERVED;
    } else if (StockReservedEvent.REJECTED.equals(reply.status())) {
      outcome = Outcome.REJECTED;
    } else {
      throw new IllegalArgumentException("Unsupported stock reservation status: " + reply.status());
    }
    useCase.handle(new HandleStockReservationCommand(
            UUID.fromString(reply.messageId()), reply.orderId(), outcome))
        .block();
  }
}
