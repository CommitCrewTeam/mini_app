package com.miniecommerce.order.adapter.outbound.persistence;
import com.miniecommerce.order.app.port.outbound.*;
import com.miniecommerce.order.domain.*;
import org.springframework.stereotype.Repository;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.*;
import java.time.*;
@Repository
public class OrderPersistenceAdapter implements SaveOrderPort, LoadOrderPort {
    private final DatabaseClient db;
    public OrderPersistenceAdapter(DatabaseClient db) { this.db = db; }
    public Mono<OrderAggregateRoot> save(OrderAggregateRoot order) {
        return db.sql("INSERT INTO orders (id,customer_id,status,shipping_fee,total_amount,created_at,updated_at) VALUES (:id,:customer,:status,:shipping,:total,:created,:updated)")
            .bind("id",order.getId()).bind("customer",order.getCustomerId()).bind("status",order.getStatus().name())
            .bind("shipping",order.getShippingFee().getAmount()).bind("total",order.totalAmount().getAmount())
            .bind("created",LocalDateTime.ofInstant(order.getCreatedAt(),ZoneOffset.UTC))
            .bind("updated",LocalDateTime.ofInstant(order.getUpdatedAt(),ZoneOffset.UTC)).fetch().rowsUpdated()
            .thenMany(Flux.fromIterable(order.getItems()).concatMap(item -> db.sql("INSERT INTO order_items (order_id,product_id,quantity,unit_price) VALUES (:id,:product,:quantity,:price)")
                .bind("id",order.getId()).bind("product",item.getProductId()).bind("quantity",item.getQuantity())
                .bind("price",item.getUnitPrice().getAmount()).fetch().rowsUpdated()))
            .then(Mono.just(order));
    }
    public Mono<OrderAggregateRoot> findById(String id) {
        return db.sql("SELECT * FROM orders WHERE id=:id").bind("id",id).map((row,meta) ->
            OrderAggregateRoot.rehydrate(id,row.get("customer_id",String.class),MoneyValue.of(row.get("shipping_fee",Long.class)),
                OrderStatus.valueOf(row.get("status",String.class)),java.util.List.of(),
                row.get("created_at",LocalDateTime.class).toInstant(ZoneOffset.UTC),
                row.get("updated_at",LocalDateTime.class).toInstant(ZoneOffset.UTC))).one()
            .flatMap(order -> db.sql("SELECT * FROM order_items WHERE order_id=:id ORDER BY id").bind("id",id)
                .map((row,meta) -> OrderItem.rehydrate(row.get("product_id",String.class),row.get("quantity",Integer.class),MoneyValue.of(row.get("unit_price",Long.class))))
                .all().collectList().map(items -> OrderAggregateRoot.rehydrate(id,order.getCustomerId(),order.getShippingFee(),order.getStatus(),items,order.getCreatedAt(),order.getUpdatedAt())));
    }
}
