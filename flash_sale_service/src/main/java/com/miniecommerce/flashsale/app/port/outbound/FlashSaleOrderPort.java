package com.miniecommerce.flashsale.app.port.outbound;

import com.miniecommerce.flashsale.domain.Reservation;
import reactor.core.publisher.Mono;

public interface FlashSaleOrderPort {
    /** Creates or resumes the same order using the reservation's durable idempotency key. */
    Mono<OrderResult> placeOrResume(Reservation reservation);

    record OrderResult(long id, String status) { }
}
