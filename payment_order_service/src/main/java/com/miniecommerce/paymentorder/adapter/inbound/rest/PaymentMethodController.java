package com.miniecommerce.paymentorder.adapter.inbound.rest;
import com.miniecommerce.common.response.ApiResponse;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import java.util.List;
@RestController
public class PaymentMethodController {
    private final DatabaseClient db;
    public PaymentMethodController(DatabaseClient db) {this.db=db;}
    @GetMapping("/api/v1/payment-methods")
    public Mono<ApiResponse<List<Method>>> active() {
        return db.sql("SELECT id,code,name,is_active FROM payment_methods WHERE is_active=true ORDER BY id")
            .map((r,m) -> new Method(r.get("id",Long.class),r.get("code",String.class),r.get("name",String.class),r.get("is_active",Boolean.class)))
            .all().collectList().map(ApiResponse::success);
    }
    public record Method(Long id,String code,String name,boolean active) {}
}
