package com.miniecommerce.order.app.service;
import com.miniecommerce.order.app.port.outbound.*;
import com.miniecommerce.common.payment.*;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Service;
import org.springframework.scheduling.annotation.Scheduled;
import reactor.core.publisher.Mono;
import java.util.UUID;
@Service
public class OrderPaymentService {
    private final DatabaseClient db;
    private final LoadOrderPort orders;
    private final TransactionPort transactions;
    private final org.slf4j.Logger log=org.slf4j.LoggerFactory.getLogger(getClass());
    public OrderPaymentService(DatabaseClient db,LoadOrderPort orders,TransactionPort transactions) {
        this.db=db;this.orders=orders;this.transactions=transactions;
    }
    public Mono<Void> stockReserved(String id) {
        return orders.findById(id).switchIfEmpty(Mono.error(new IllegalArgumentException("Order not found: "+id)))
            .flatMap(order -> db.sql("INSERT INTO order_payment (order_id,status) VALUES (:id,'PENDING') ON CONFLICT (order_id) DO NOTHING")
                .bind("id",id).fetch().rowsUpdated()).then();
    }
    @Scheduled(fixedDelayString="${app.payment.poll-delay-ms:1000}")
    public Mono<Void> tick() {
        return Mono.defer(() -> db.sql("SELECT order_id,status FROM order_payment WHERE status NOT IN ('SUCCEEDED','FAILED') ORDER BY updated_at LIMIT 50")
            .map((r,m) -> new Pending(r.get("order_id",String.class),r.get("status",String.class))).all()
            .concatMap(row -> advance(row).onErrorResume(error -> {
                log.warn("Transaction step retained for retry orderId={}",row.id(),error);
                return db.sql("UPDATE order_payment SET updated_at=CURRENT_TIMESTAMP WHERE order_id=:id")
                    .bind("id",row.id()).fetch().rowsUpdated().then();
            })).then());
    }
    private Mono<Void> advance(Pending row) {
        Mono<PaymentView> result="PENDING".equals(row.status()) ? orders.findById(row.id()).flatMap(order ->
            transactions.submit(new PaymentCommand(order.getId(),UUID.fromString(order.getCustomerId()),order.totalAmount().getAmount(),"VND")))
            : transactions.find(row.id());
        return result.flatMap(view -> db.sql("UPDATE order_payment SET status=:status,updated_at=CURRENT_TIMESTAMP WHERE order_id=:id")
            .bind("id",row.id()).bind("status",view.status().name()).fetch().rowsUpdated()).then();
    }
    public Mono<PaymentView> find(String id) { return transactions.find(id); }
    private record Pending(String id,String status) {}
}
