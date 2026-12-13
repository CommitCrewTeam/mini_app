package com.miniecommerce.shipping.adapter.outbound.persistence;

import java.io.Serializable;
import java.util.Objects;

public class ShippingInboxId implements Serializable {
    public String consumer;
    public Long eventId;

    public ShippingInboxId() {
    }

    public ShippingInboxId(String consumer, Long eventId) {
        this.consumer = consumer;
        this.eventId = eventId;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        ShippingInboxId that = (ShippingInboxId) o;
        return Objects.equals(consumer, that.consumer) && Objects.equals(eventId, that.eventId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(consumer, eventId);
    }
}
