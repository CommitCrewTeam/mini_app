package com.miniecommerce.flashsale.app.port.outbound;

import com.miniecommerce.flashsale.domain.Campaign;
import com.miniecommerce.flashsale.domain.Reservation;
import java.time.Instant;
import java.util.UUID;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface FlashSaleRepositoryPort {
    Mono<Campaign> create(Campaign campaign);
    Mono<Campaign> campaign(UUID id, boolean forUpdate);
    Mono<Instant> databaseTime();
    Mono<Reservation> find(UUID id);
    Mono<Reservation> findByKey(long customerId, String key);
    Mono<Long> used(UUID campaignId, Long customerId);
    Mono<Reservation> insert(Reservation reservation);
    Mono<Reservation> begin(UUID id);
    Mono<Void> recordOrder(UUID id, long orderId, String orderStatus);
    Mono<Void> retryLater(UUID id, String error);
    Flux<UUID> due(int limit);
}
