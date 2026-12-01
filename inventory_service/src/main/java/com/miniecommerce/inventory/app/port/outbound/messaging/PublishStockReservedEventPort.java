package com.miniecommerce.inventory.app.port.outbound.messaging;

public interface PublishStockReservedEventPort {

  void publishStockReservationResult(String orderId, String status);
}
