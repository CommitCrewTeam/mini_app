package com.miniecommerce.order.adapter.outbound.persistence.jpa;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.common.anotation.flow.FlowNext;
import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.common.anotation.flow.FlowTransport;
import com.miniecommerce.order.adapter.outbound.client.InventoryClient;
import com.miniecommerce.order.adapter.outbound.client.dto.StockReservationResponse;
import com.miniecommerce.order.adapter.outbound.persistence.jpa.entity.OrderBatchDraftJpaEntity;
import com.miniecommerce.order.adapter.outbound.persistence.jpa.entity.OrderItemJpaEntity;
import com.miniecommerce.order.adapter.outbound.persistence.jpa.entity.OrderJpaEntity;
import com.miniecommerce.order.adapter.outbound.persistence.jpa.entity.OrderOutboxJpaEntity;
import com.miniecommerce.order.adapter.outbound.persistence.jpa.mapper.OrderBatchJpaMapper;
import com.miniecommerce.order.app.port.outbound.persistence.BlockingOrderBatchImportRepositoryPort;
import com.miniecommerce.order.domain.OrderBatchDraft;
import com.miniecommerce.order.domain.OrderFlowPojo.PaymentCommand;
import com.miniecommerce.order.domain.OrderFlowPojo.ReserveStockCommand;
import com.miniecommerce.order.domain.OrderStatus;
import com.miniecommerce.order.domain.enums.OrderBatchDraftStatus;
import com.miniecommerce.order.domain.enums.OrderBatchImportStatus;
import com.miniecommerce.order.domain.event.OrderPlacedEvent;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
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
 * row and the {@code notification.order_placed.command} outbox message. Stock is then reserved
 * synchronously over HTTP after the chunk commits; on RESERVED the order advances to
 * PAYMENT_PROCESSING and a payment command is appended to the outbox, on REJECTED the order is
 * cancelled. A failed inventory call leaves the order PENDING so it can be retried.
 */
@Repository
public class BlockingOrderBatchImportRepositoryAdapter
        implements BlockingOrderBatchImportRepositoryPort {

    private static final Logger log =
            LoggerFactory.getLogger(BlockingOrderBatchImportRepositoryAdapter.class);
    private static final String RESERVED = "RESERVED";
    private static final String REJECTED = "REJECTED";

    private final OrderJpaRepository orderRepository;
    private final OrderItemJpaRepository orderItemRepository;
    private final OrderOutboxJpaRepository orderOutboxRepository;
    private final OrderBatchDraftJpaRepository draftRepository;
    private final OrderBatchImportJpaRepository importRepository;
    private final OrderBatchJpaMapper jpaMapper;
    private final ObjectMapper mapper;
    private final InventoryClient inventoryClient;
    private final TransactionTemplate newTransaction;
    private final String orderTopic;
    private final String paymentCommandTopic;

    public BlockingOrderBatchImportRepositoryAdapter(
            OrderJpaRepository orderRepository,
            OrderItemJpaRepository orderItemRepository,
            OrderOutboxJpaRepository orderOutboxRepository,
            OrderBatchDraftJpaRepository draftRepository,
            OrderBatchImportJpaRepository importRepository,
            OrderBatchJpaMapper jpaMapper,
            ObjectMapper mapper,
            InventoryClient inventoryClient,
            PlatformTransactionManager transactionManager,
            @Value("${app.kafka.topics.order-placed}") String orderTopic,
            @Value("${app.kafka.topics.create-payment-command}") String paymentCommandTopic) {
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.orderOutboxRepository = orderOutboxRepository;
        this.draftRepository = draftRepository;
        this.importRepository = importRepository;
        this.jpaMapper = jpaMapper;
        this.mapper = mapper;
        this.inventoryClient = inventoryClient;
        this.orderTopic = orderTopic;
        this.paymentCommandTopic = paymentCommandTopic;
        this.newTransaction = new TransactionTemplate(transactionManager);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Override
    public void saveAll(Long batchId, Iterable<? extends OrderBatchDraft> drafts) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        List<OrderBatchDraftJpaEntity> rows = new ArrayList<>();
        for (OrderBatchDraft draft : drafts) {
            rows.add(jpaMapper.toNewDraftEntity(batchId, now, draft));
        }
        if (rows.isEmpty()) return;
        draftRepository.saveAll(rows);
    }

    @Override
    public void writeUploadResult(Long batchId, boolean succeeded) {
        String target = succeeded
                ? OrderBatchImportStatus.PENDING.name()
                : OrderBatchImportStatus.UPLOAD_FAILED.name();
        importRepository.transitionStatus(
                batchId, OrderBatchImportStatus.UPLOAD_IN_PROGRESS.name(), target);
    }

    @Override
    public List<OrderBatchDraft> findApprovalPage(Long batchId, long afterId, int size) {
        return draftRepository
                .findByBatchIdAndIdGreaterThanOrderByIdAsc(batchId, afterId, PageRequest.of(0, size))
                .stream()
                .map(jpaMapper::toDomain)
                .toList();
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
        OffsetDateTime nowTz = OffsetDateTime.now(ZoneOffset.UTC);
        List<ApprovedOrder> orders = new ArrayList<>(drafts.size());
        List<OrderItemJpaEntity> items = new ArrayList<>(drafts.size());
        List<OrderOutboxJpaEntity> outbox = new ArrayList<>(drafts.size() * 2);
        for (OrderBatchDraft draft : drafts) {
            if (draft.status() == OrderBatchDraftStatus.APPROVED) continue;
            OrderJpaEntity order = jpaMapper.toPendedOrder(batchId, draft, now);
            // Sequence generator assigns the id during persist, so items and outbox rows
            // can reference it immediately.
            orderRepository.save(order);
            orders.add(new ApprovedOrder(draft, order.id, order.totalAmount));
            items.add(jpaMapper.toOrderItem(order.id, draft));
            outbox.add(newOrderPlacedOutbox(order.id, draft, order.totalAmount, now, nowTz));
        }
        if (orders.isEmpty()) return;

        orderItemRepository.saveAll(items);
        orderOutboxRepository.saveAll(outbox);
        markDraftsApproved(batchId, orders, nowTz);

        // Never call inventory while the chunk transaction is open: reserve only after it commits.
        scheduleReservation(orders);
    }

    @Override
    public void writeApproveResult(Long batchId, boolean succeeded) {
        String target = succeeded
                ? OrderBatchImportStatus.APPROVE_SUCCEEDED.name()
                : OrderBatchImportStatus.APPROVE_FAILED.name();
        importRepository.transitionStatus(
                batchId, OrderBatchImportStatus.APPROVE_IN_PROGRESS.name(), target);
    }

    private OrderOutboxJpaEntity newOrderPlacedOutbox(
            Long orderId, OrderBatchDraft draft, long totalAmount,
            LocalDateTime now, OffsetDateTime nowTz) {
        String eventId = UUID.randomUUID().toString();
        OrderPlacedEvent placed = new OrderPlacedEvent(
                eventId,
                orderId,
                draft.accountId(),
                List.of(new OrderPlacedEvent.Item(
                        draft.productId(), draft.quantity(), draft.unitPrice())),
                draft.shippingFee(),
                totalAmount,
                OrderStatus.PENDING,
                now.toInstant(ZoneOffset.UTC),
                draft.sagaStepFail());
        return outboxMessage(eventId, orderId, orderTopic, "OrderPlacedEvent", serialize(placed), nowTz);
    }

    private OrderOutboxJpaEntity outboxMessage(
            String eventId, Long orderId, String topic, String eventType, String payload,
            OffsetDateTime now) {
        OrderOutboxJpaEntity row = new OrderOutboxJpaEntity();
        row.id = eventId;
        row.aggregateId = orderId.toString();
        row.aggregateType = "Order";
        row.topic = topic;
        row.messageKey = orderId.toString();
        row.eventType = eventType;
        row.payload = payload;
        row.status = "PENDING";
        row.createdAt = now;
        row.attempts = 0;
        row.nextAttemptAt = now;
        return row;
    }

    private void markDraftsApproved(Long batchId, List<ApprovedOrder> orders, OffsetDateTime now) {
        Map<Long, ApprovedOrder> byDraftId = new HashMap<>(orders.size() * 2);
        for (ApprovedOrder order : orders) {
            byDraftId.put(order.draft().id(), order);
        }
        for (OrderBatchDraftJpaEntity row : draftRepository.findAllById(byDraftId.keySet())) {
            ApprovedOrder order = byDraftId.get(row.id);
            if (order == null) continue;
            row.status = OrderBatchDraftStatus.APPROVED.name();
            row.orderId = order.orderId();
            row.error = null;
            row.updatedAt = now;
        }
        // Rows are managed inside the chunk transaction; dirty checking flushes the update.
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
                markOrderFailed(order.orderId(), error.getMessage());
                log.warn("Stock reservation failed for batch order {}", order.orderId(), error);
            }
        }
    }

    private void applyReservationResult(ApprovedOrder order, String status) {
        if (RESERVED.equals(status)) {
            newTransaction.executeWithoutResult(
                    ignored -> {
                        if (orderRepository.advanceToPaymentProcessing(order.orderId()) == 0) {
                            return;
                        }
                        orderOutboxRepository.save(newPaymentOutbox(order));
                    });
            return;
        }
        if (REJECTED.equals(status)) {
            markOrderFailed(order.orderId(), "Stock reservation rejected");
            return;
        }
        markOrderFailed(order.orderId(), "Unexpected stock reservation status: " + status);
        log.warn("Unexpected stock reservation status {} for batch order {}", status, order.orderId());
    }

    private void markOrderFailed(Long orderId, String error) {
        String message = error == null || error.isBlank() ? "Saga step failed" : error;
        if (message.length() > 1000) {
            message = message.substring(0, 1000);
        }
        String failure = message;
        newTransaction.executeWithoutResult(
                ignored -> orderRepository.cancel(orderId, failure));
    }

    private ReserveStockCommand toReserveCommand(ApprovedOrder order) {
        OrderBatchDraft draft = order.draft();
        return new ReserveStockCommand(
                UUID.randomUUID().toString(),
                order.orderId(),
                1,
                List.of(new ReserveStockCommand.Item(
                        Long.parseLong(draft.productId()), draft.quantity())), draft.sagaStepFail());
    }

    private OrderOutboxJpaEntity newPaymentOutbox(ApprovedOrder order) {
        PaymentCommand payment = new PaymentCommand(
                order.orderId(),
                order.draft().accountId(),
                order.totalAmount(),
                "VND", order.draft().sagaStepFail());
        return outboxMessage(
                UUID.randomUUID().toString(),
                order.orderId(),
                paymentCommandTopic,
                "PaymentCommand",
                serialize(payment),
                OffsetDateTime.now(ZoneOffset.UTC));
    }

    private String serialize(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception error) {
            throw new IllegalStateException("Cannot serialize outbox message", error);
        }
    }

    private record ApprovedOrder(
            OrderBatchDraft draft, Long orderId, long totalAmount) {
    }
}
