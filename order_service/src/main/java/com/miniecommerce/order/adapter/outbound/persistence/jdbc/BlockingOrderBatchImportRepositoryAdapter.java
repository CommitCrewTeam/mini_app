package com.miniecommerce.order.adapter.outbound.persistence.jdbc;

import com.miniecommerce.common.anotation.flow.FlowTransport;
import com.miniecommerce.common.anotation.flow.FlowNext;
import com.miniecommerce.common.anotation.flow.FlowStep;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Blocking write side used by the Spring Batch jobs.
 *
 * <p>Approval creates orders exactly like the normal checkout flow: one PENDING order row,
 * its item row and the {@code order.placed} / {@code inventory.reserve_stock.command} outbox
 * messages. Inventory and payment then continue asynchronously through the existing flow.
 */
@Repository
public class BlockingOrderBatchImportRepositoryAdapter
        implements BlockingOrderBatchImportRepositoryPort {

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final String orderTopic;
    private final String inventoryTopic;

    public BlockingOrderBatchImportRepositoryAdapter(
            JdbcTemplate jdbc,
            ObjectMapper mapper,
            @Value("${app.kafka.topics.order-placed}") String orderTopic,
            @Value("${app.kafka.topics.reserve-stock-command:inventory.reserve_stock.command}")
                    String inventoryTopic) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.orderTopic = orderTopic;
        this.inventoryTopic = inventoryTopic;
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
                        rs.getString("account_id"),
                        rs.getString("product_id"),
                        rs.getInt("quantity"),
                        rs.getLong("unit_price"),
                        rs.getLong("shipping_fee"),
                        rs.getString("order_id"),
                        OrderBatchDraftStatus.valueOf(rs.getString("status")),
                        rs.getString("error"),
                        rs.getObject("created_at", java.time.OffsetDateTime.class),
                        rs.getObject("updated_at", java.time.OffsetDateTime.class)),
                batchId, afterId, size);
    }

    @Override
    @FlowStep(
      flow = "place-order",
      id = "order.approve-batch-chunk",
      next = {
          @FlowNext(step = "inventory.reserve", via = FlowTransport.OUTBOX_KAFKA, when = "Approved drafts"),
          @FlowNext(step = "notification.order-placed", via = FlowTransport.OUTBOX_KAFKA, when = "Approved drafts")
      })
    public void approveChunk(Long batchId, List<OrderBatchDraft> drafts) {
        if (drafts.isEmpty()) return;

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        List<ApprovedOrder> orders = new ArrayList<>(drafts.size());
        for (OrderBatchDraft draft : drafts) {
            if (draft.status() == OrderBatchDraftStatus.APPROVED) continue;
            String orderId = UUID.randomUUID().toString();
            long totalAmount = (long) draft.quantity() * draft.unitPrice() + draft.shippingFee();
            orders.add(new ApprovedOrder(draft, orderId, totalAmount, now));
        }
        if (orders.isEmpty()) return;

        insertOrders(batchId, orders);
        insertOrderItems(orders);
        insertOutbox(orders, now);
        markDraftsApproved(batchId, orders);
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
                ps.setString(1, order.orderId());
                ps.setString(2, order.draft().accountId());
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
                ps.setString(1, order.orderId());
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

    private void insertOutbox(List<ApprovedOrder> orders, LocalDateTime now) {
        Instant occurredAt = now.toInstant(ZoneOffset.UTC);
        List<Object[]> args = new ArrayList<>(orders.size() * 2);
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
                    order.orderId(),
                    orderTopic,
                    order.orderId(),
                    "OrderPlacedEvent",
                    serialize(placed)
            });

            String messageId = UUID.randomUUID().toString();
            ReserveStockCommand reserve = new ReserveStockCommand(
                    messageId,
                    order.orderId(),
                    1,
                    List.of(new ReserveStockCommand.Item(
                            Long.parseLong(draft.productId()), draft.quantity())));
            args.add(new Object[]{
                    messageId,
                    order.orderId(),
                    inventoryTopic,
                    order.orderId(),
                    "ReserveStockCommand",
                    serialize(reserve)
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
                ps.setString(2, order.orderId());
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
            OrderBatchDraft draft, String orderId, long totalAmount, LocalDateTime createdAt) {
    }
}
