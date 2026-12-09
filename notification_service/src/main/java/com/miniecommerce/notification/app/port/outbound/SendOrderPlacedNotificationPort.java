package com.miniecommerce.notification.app.port.outbound;

import com.miniecommerce.notification.domain.event.OrderPlaced;

public interface SendOrderPlacedNotificationPort {

    String send();

    default String send(OrderPlaced event) {
        return send();
    }
}
