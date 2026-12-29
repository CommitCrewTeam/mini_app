package com.miniecommerce.flashsale.app.port.inbound;

import com.miniecommerce.flashsale.app.command.BuyFlashSaleCommand;
import com.miniecommerce.flashsale.domain.Campaign;
import com.miniecommerce.flashsale.domain.Reservation;
import java.util.UUID;
import reactor.core.publisher.Mono;

public interface FlashSaleUseCase {
    Mono<Campaign> create(Campaign campaign);
    Mono<Campaign> campaign(UUID id);
    Mono<Reservation> buy(BuyFlashSaleCommand command);
    Mono<Reservation> reservation(UUID id, long customerId);
    Mono<Void> recover();
}
