package com.miniecommerce.order.app.command;

import java.util.UUID;

public record HandleStockReservationCommand(UUID messageId, String orderId, Outcome outcome) {
  public enum Outcome { RESERVED, REJECTED }
}
