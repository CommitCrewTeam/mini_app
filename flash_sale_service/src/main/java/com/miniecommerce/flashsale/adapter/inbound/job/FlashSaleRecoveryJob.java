package com.miniecommerce.flashsale.adapter.inbound.job;

import com.miniecommerce.flashsale.app.port.inbound.FlashSaleUseCase;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
@ConditionalOnProperty(name = "app.flash-sale.recovery-enabled", havingValue = "true", matchIfMissing = true)
public class FlashSaleRecoveryJob {
    private final FlashSaleUseCase useCase;

    public FlashSaleRecoveryJob(FlashSaleUseCase useCase) {
        this.useCase = useCase;
    }

    @Scheduled(fixedDelayString = "${app.flash-sale.recovery-delay-ms:10000}")
    public Mono<Void> recover() {
        return Mono.defer(useCase::recover);
    }
}
