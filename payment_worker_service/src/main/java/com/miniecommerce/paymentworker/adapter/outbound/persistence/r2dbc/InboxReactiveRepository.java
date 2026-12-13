package com.miniecommerce.paymentworker.adapter.outbound.persistence.r2dbc;

import java.util.UUID;

import com.miniecommerce.paymentworker.adapter.outbound.persistence.r2dbc.entity.InboxEntity;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import reactor.core.publisher.Mono;

public interface InboxReactiveRepository extends Repository<InboxEntity, UUID> {
    @Modifying
    @Query("""
            INSERT INTO inbox (consumer, event_id) VALUES (:consumer, :eventId)
            ON CONFLICT (consumer, event_id) DO NOTHING
            """)
    Mono<Boolean> insertIfAbsent(@Param("consumer") String consumer, @Param("eventId") UUID eventId);

}
