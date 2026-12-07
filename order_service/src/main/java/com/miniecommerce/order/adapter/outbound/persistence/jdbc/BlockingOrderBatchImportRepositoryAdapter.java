package com.miniecommerce.order.adapter.outbound.persistence.jdbc;

import com.miniecommerce.common.anotation.flow.FlowTransport;
import com.miniecommerce.common.anotation.flow.FlowNext;
import com.miniecommerce.common.anotation.flow.FlowStep;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.order.adapter.outbound.client.InventoryClient;
import com.miniecommerce.order.adapter.outbound.client.dto.StockReservationResponse;
import com.miniecommerce.order.domain.OrderFlowPojo.PaymentCommand;
import com.miniecommerce.order.domain.OrderFlowPojo.ReserveStockCommand;
import com.miniecommerce.order.app.port.outbound.persistence.BlockingOrderBatchImportRepositoryPort;
import com.miniecommerce.order.domain.OrderBatchDraft;
import com.miniecommerce.order.domain.OrderStatus;
import com.miniecommerce.order.domain.enums.OrderBatchDraftStatus;
import com.miniecommerce.order.domain.enums.OrderBatchImportStatus;
import com.miniecommerce.order.domain.event.OrderPlacedEvent;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Blocking write side used by the Spring Batch jobs.
 *
 * <p>Approval creates orders exactly like the normal checkout flow: one PENDING order row, its item
 * row and the {@code notification.order_placed.command} outbox message. Stock is then reserved synchronously over HTTP
 * after the chunk commits; on RESERVED the order advances to PAYMENT_PROCESSING and a payment
 * command is appended to the outbox, on REJECTED the order is cancelled. A failed inventory call
 * leaves the order PENDING so it can be retried.
 */
@Repository
public class BlockingOrderBatchImportRepositoryAdapter
        implements BlockingOrderBatchImportRepositoryPort {

    private static final Logger log =
            LoggerFactory.getLogger(BlockingOrderBatchImportRepositoryAdapter.class);
    private static final String RESERVED = "RESERVED";
    private static final String REJECTED = "REJECTED";

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final InventoryClient inventoryClient;
    private final TransactionTemplate newTransaction;
    private final String orderTopic;
    private final String paymentCommandTopic;

    public BlockingOrderBatchImportRepositoryAdapter(
            JdbcTemplate jdbc,
            ObjectMapper mapper,
            InventoryClient inventoryClient,
            PlatformTransactionManager transactionManager,
            @Value("${app.kafka.topics.order-placed}") String orderTopic,
            @Value("${app.kafka.topics.create-payment-command}") String paymentCommandTopic) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.inventoryClient = inventoryClient;
        this.orderTopic = orderTopic;
        this.paymentCommandTopic = paymentCommandTopic;
        this.newTransaction = new TransactionTemplate(transactionManager);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Override
    public void saveAll(Long batchId, Iterable<? extends OrderBatchDraft> drafts) {
        List<Object[]> args = new ArrayList<>();
        for (OrderBatchDraft draft : drafts) {
            args.add(new Object[]{
                    batchId,
                    draft.rowNumber(),
                    draft.accountId(),
                    draft.productId(),
                    draft.quantity(),
                    draft.unitPrice(),
                    draft.shippingFee(),
                    OrderBatchDraftStatus.PENDING.name()
            });
        }
        if (args.isEmpty()) return;
        jdbc.batchUpdate("""
                INSERT INTO order_batch_draft
                    (batch_id, row_number, account_id, product_id, quantity, unit_price,
                     shipping_fee, status)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, args);
    }

    @Override
    public void writeUploadResult(Long batchId, boolean succeeded) {
        String target = succeeded
                ? OrderBatchImportStatus.PENDING.name()
                : OrderBatchImportStatus.UPLOAD_FAILED.name();
        jdbc.update("""
                UPDATE order_batch_import
                SET status = ?, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND status = ?
                """, target, batchId, OrderBatchImportStatus.UPLOAD_IN_PROGRESS.name());
    }

    @Override
    public List<OrderBatchDraft> findApprovalPage(Long batchId, long afterId, int size) {
        return jdbc.query("""
                SELECT id, batch_id, row_number, account_id, product_id, quantity,
                       unit_price, shipping_fee, order_id, status, error, created_at, updated_at
                FROM order_batch_draft
                WHERE batch_id = ? AND id > ?
                ORDER BY id
                LIMIT ?
                """, (rs, rowNum) -> new OrderBatchDraft(
                        rs.getLong("id"),
                        rs.getLong("batch_id"),
                        rs.getLong("row_number"),
                        rs.getObject("account_id", Long.class),
                        rs.getString("product_id"),
                        rs.getInt("quantity"),
                        rs.getLong("unit_price"),
                        rs.getLong("shipping_fee"),
                        rs.getObject("order_id", Long.class),
                        OrderBatchDraftStatus.valueOf(rs.getString("status")),
                        rs.getString("error"),
                        rs.getObject("created_at", java.time.OffsetDateTime.class),
                        rs.getObject("updated_at", java.time.OffsetDateTime.class)),
                batchId, afterId, size);
    }

    @Override
    @FlowStep(
      flow = "place_order",
      id = "order.approve_batch_chunk",
      next = {
          @FlowNext(step = "inventory.reserve", via = FlowTransport.HTTP, when = "Chunk committed"),
          @FlowNext(step = "notification.order_placed.command", via = FlowTransport.OUTBOX_KAFKA, when = "Approved drafts"),
          @FlowNext(step = "order.prepare_payment", via = FlowTransport.OUTBOX_KAFKA, when = "Stock reserved")
      })
    public void approveChunk(Long batchId, List<OrderBatchDraft> drafts) {
        if (drafts.isEmpty()) return;

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        List<ApprovedOrder> orders = new ArrayList<>(drafts.size());
        for (OrderBatchDraft draft : drafts) {
            if (draft.status() == OrderBatchDraftStatus.APPROVED) continue;
            Long orderId = jdbc.queryForObject("SELECT nextval('orders_id_seq')", Long.class);
            long totalAmount = (long) draft.quantity() * draft.unitPrice() + draft.shippingFee();
            orders.add(new ApprovedOrder(draft, orderId, totalAmount, now));
        }
        if (orders.isEmpty()) return;

        insertOrders(batchId, orders);
        insertOrderItems(orders);
        insertOrderPlacedOutbox(orders, now);
        markDraftsApproved(batchId, orders);

        // Never call inventory while the chunk transaction is open: reserve only after it commits.
        scheduleReservation(orders);
    }

    @Override
    public void writeApproveResult(Long batchId, boolean succeeded) {
        String target = succeeded
                ? OrderBatchImportStatus.APPROVE_SUCCEEDED.name()
                : OrderBatchImportStatus.APPROVE_FAILED.name();
        jdbc.update("""
                UPDATE order_batch_import
                SET status = ?, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND status = ?
                """, target, batchId, OrderBatchImportStatus.APPROVE_IN_PROGRESS.name());
    }

    private void scheduleReservation(List<ApprovedOrder> orders) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            reserveStock(orders);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        reserveStock(orders);
                    }
                });
    }

    private void reserveStock(List<ApprovedOrder> orders) {
        for (ApprovedOrder order : orders) {
            try {
                StockReservationResponse response =
                        inventoryClient.reserveStock(toReserveCommand(order));
                applyReservationResult(order, response == null ? null : response.status());
            } catch (RuntimeException error) {
                // Leave the order PENDING so an operator or a retry can reserve stock later.
                log.warn(
                        "Stock reservation failed for batch order {}; order stays PENDING",
                        order.orderId(),
                        error);
            }
        }
    }

    private void applyReservationResult(ApprovedOrder order, String status) {
        if (RESERVED.equals(status)) {
            newTransaction.executeWithoutResult(
                    ignored -> {
                        int advanced = jdbc.update("""
                                UPDATE orders
                                SET status = ?, updated_at = CURRENT_TIMESTAMP
                                WHERE id = ? AND status = ?
                                """,
                                OrderStatus.PAYMENT_PROCESSING.name(),
                                order.orderId(),
                                OrderStatus.PENDING.name());
                        if (advanced == 0) {
                            return;
                        }
                        insertPaymentOutbox(order);
                    });
            return;
        }
        if (REJECTED.equals(status)) {
            newTransaction.executeWithoutResult(
                    ignored -> jdbc.update("""
                            UPDATE orders
                            SET status = ?, updated_at = CURRENT_TIMESTAMP
                            WHERE id = ? AND status = ?
                            """,
                            OrderStatus.CANCELLED.name(),
                            order.orderId(),
                            OrderStatus.PENDING.name()));
            return;
        }
        log.warn(
                "Unexpected stock reservation status {} for batch order {}; order stays PENDING",
                status,
                order.orderId());
    }

    private ReserveStockCommand toReserveCommand(ApprovedOrder order) {
        OrderBatchDraft draft = order.draft();
        return new ReserveStockCommand(
                UUID.randomUUID().toString(),
                order.orderId(),
                1,
                List.of(new ReserveStockCommand.Item(
                        Long.parseLong(draft.productId()), draft.quantity())));
    }

    private void insertPaymentOutbox(ApprovedOrder order) {
        String eventId = UUID.randomUUID().toString();
        PaymentCommand payment = new PaymentCommand(
                order.orderId(),
                order.draft().accountId(),
                order.totalAmount(),
                "VND");
        jdbc.update("""
                INSERT INTO order_outbox
                    (id, aggregate_id, aggregate_type, topic, message_key, event_type, payload)
                VALUES (?, ?, 'Order', ?, ?, ?, ?)
                """,
                eventId,
                order.orderId().toString(),
                paymentCommandTopic,
                order.orderId().toString(),
                "PaymentCommand",
                serialize(payment));
    }

    private void insertOrders(Long batchId, List<ApprovedOrder> orders) {
        jdbc.batchUpdate("""
                INSERT INTO orders
                    (id, customer_id, status, shipping_fee, total_amount, created_at, updated_at,
                     batch_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int i) throws SQLException {
                ApprovedOrder order = orders.get(i);
                ps.setLong(1, order.orderId());
                ps.setLong(2, order.draft().accountId());
                ps.setString(3, OrderStatus.PENDING.name());
                ps.setLong(4, order.draft().shippingFee());
                ps.setLong(5, order.totalAmount());
                ps.setObject(6, order.createdAt());
                ps.setObject(7, order.createdAt());
                ps.setLong(8, batchId);
            }

            @Override
            public int getBatchSize() {
                return orders.size();
            }
        });
    }

    private void insertOrderItems(List<ApprovedOrder> orders) {
        jdbc.batchUpdate("""
                INSERT INTO order_items (order_id, product_id, quantity, unit_price)
                VALUES (?, ?, ?, ?)
                """, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int i) throws SQLException {
                ApprovedOrder order = orders.get(i);
                ps.setLong(1, order.orderId());
                ps.setString(2, order.draft().productId());
                ps.setInt(3, order.draft().quantity());
                ps.setLong(4, order.draft().unitPrice());
            }

            @Override
            public int getBatchSize() {
                return orders.size();
            }
        });
    }

    private void insertOrderPlacedOutbox(List<ApprovedOrder> orders, LocalDateTime now) {
        Instant occurredAt = now.toInstant(ZoneOffset.UTC);
        List<Object[]> args = new ArrayList<>(orders.size());
        for (ApprovedOrder order : orders) {
            OrderBatchDraft draft = order.draft();
            String eventId = UUID.randomUUID().toString();
            OrderPlacedEvent placed = new OrderPlacedEvent(
                    eventId,
                    order.orderId(),
                    draft.accountId(),
                    List.of(new OrderPlacedEvent.Item(
                            draft.productId(), draft.quantity(), draft.unitPrice())),
                    draft.shippingFee(),
                    order.totalAmount(),
                    OrderStatus.PENDING,
                    occurredAt);
            args.add(new Object[]{
                    eventId,
                    order.orderId().toString(),
                    orderTopic,
                    order.orderId().toString(),
                    "OrderPlacedEvent",
                    serialize(placed)
            });
        }
        jdbc.batchUpdate("""
                INSERT INTO order_outbox
                    (id, aggregate_id, aggregate_type, topic, message_key, event_type, payload)
                VALUES (?, ?, 'Order', ?, ?, ?, ?)
                """, args);
    }

    private void markDraftsApproved(Long batchId, List<ApprovedOrder> orders) {
        jdbc.batchUpdate("""
                UPDATE order_batch_draft
                SET status = ?, order_id = ?, error = NULL, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND batch_id = ?
                """, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int i) throws SQLException {
                ApprovedOrder order = orders.get(i);
                ps.setString(1, OrderBatchDraftStatus.APPROVED.name());
                ps.setLong(2, order.orderId());
                ps.setLong(3, order.draft().id());
                ps.setLong(4, batchId);
            }

            @Override
            public int getBatchSize() {
                return orders.size();
            }
        });
    }

    private String serialize(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception error) {
            throw new IllegalStateException("Cannot serialize outbox message", error);
        }
    }

    private record ApprovedOrder(
            OrderBatchDraft draft, Long orderId, long totalAmount, LocalDateTime createdAt) {
    }
}
