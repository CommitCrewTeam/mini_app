package com.miniecommerce.inventory.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.inventory.adapter.outbound.persistence.r2dbc.entity.PhoneEntity;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Mono;

public interface PhoneReactiveRepository extends ReactiveCrudRepository<PhoneEntity, Long> {

    @Query(
            """
                    SELECT * FROM phone
                    WHERE id = :id AND active = true AND stock >= :quantity
                    FOR UPDATE
                    """)
    Mono<PhoneEntity> lockAvailable(@Param("id") long id, @Param("quantity") int quantity);

    @Modifying
    @Query(
            """
                    UPDATE phone
                    SET stock = stock - :quantity, version = version + 1
                    WHERE id = :id AND stock >= :quantity AND active = true
                    """)
    Mono<Long> deductStock(@Param("id") long id, @Param("quantity") int quantity);

    /**
     * Adds stock back when a reservation is released.
     */
    @Modifying
    @Query(
            """
                    UPDATE phone
                    SET stock = stock + :quantity, version = version + 1
                    WHERE id = :id
                    """)
    Mono<Long> restock(@Param("id") long id, @Param("quantity") int quantity);
}
