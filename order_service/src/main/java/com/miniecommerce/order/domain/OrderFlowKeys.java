package com.miniecommerce.order.domain;

/**
 * The single source of truth for idempotency keys of the {@code place_order} flow.
 *
 * <p>Every hop of the flow deduplicates on the <b>order id</b>. These keys make that contract
 * explicit and deterministic, so a retry of any step reuses the same key instead of minting a
 * fresh random UUID that reads like an idempotency key but is not.
 *
 * <p>Dedup points of the flow, and the key each one uses:
 *
 * <ul>
 *   <li>{@code order.create} (POST /orders): client-supplied {@code Idempotency-Key} header,
 *       stored on {@code orders.idempotency_key} (unique). A replay returns the existing order;
 *       a different payload under the same key is a 409.
 *   <li>{@code inventory.reserve} (HTTP): inventory keys the reservation row on the order id and
 *       rejects a same-order-different-items call through the payload fingerprint; the message id
 *       sent alongside is {@link #stockReservation(Long)}, stable across retries.
 *   <li>{@code order.create_payment.command.payment_order} (outbox/Kafka): the payment_order row is
 *       keyed on the order id ({@code ON CONFLICT (id) DO NOTHING}) plus a full payload compare;
 *       the outbox row id is {@link #paymentCommand(Long)} with
 *       {@code ON CONFLICT (order_id, event_type) DO NOTHING}.
 *   <li>{@code order.order_placed.command.notification} (outbox/Kafka): event id
 *       {@link #orderPlacedEvent(Long)}; one event per order even if the publishing job retries.
 *   <li>{@code payment_order.payment_result.reply.order} (inbox/Kafka): {@code (consumer, orderId)} inbox row,
 *       so a redelivered reply moves the order exactly once.
 *   <li>{@code inventory.commit_reservation} / {@code inventory.release_reservation} (HTTP):
 *       path parameter is the order id; both endpoints are idempotent per order.
 *   <li>{@code order.create_shipment.command.shipping} (outbox/Kafka): outbox row id
 *       {@link #shipmentCommand(Long)}; shipping keys its shipment row on the order id.
 *   <li>{@code shipping.shipment_result.reply.order} (inbox/Kafka): {@code (consumer, orderId)}
 *       inbox row, so a redelivered reply moves the order exactly once.
 * </ul>
 *
 * <p>Rule: any new hop of this flow derives its key from the order id here. Never generate a
 * random UUID for a field whose name suggests idempotency.
 */
public final class OrderFlowKeys {

    private static final String FLOW = "place-order";

    private OrderFlowKeys() {
    }

    /**
     * Message id of the synchronous stock-reservation call; stable across retries.
     */
    public static String stockReservation(Long orderId) {
        return FLOW + ":" + orderId + ":reserve";
    }

    /**
     * Outbox row id of the payment command; one payment command per order.
     */
    public static String paymentCommand(Long orderId) {
        return FLOW + ":" + orderId + ":payment";
    }

    /**
     * Event id of the order-placed notification event; one event per order.
     */
    public static String orderPlacedEvent(Long orderId) {
        return FLOW + ":" + orderId + ":order-placed";
    }

    /**
     * Outbox row id of the create-shipment command; one shipment command per paid order.
     */
    public static String shipmentCommand(Long orderId) {
        return FLOW + ":" + orderId + ":shipment";
    }
}
