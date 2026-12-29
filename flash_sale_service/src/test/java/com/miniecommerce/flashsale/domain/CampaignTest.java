package com.miniecommerce.flashsale.domain;

import com.miniecommerce.common.exception.AppException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CampaignTest {
    private final Instant start = Instant.parse("2026-01-01T00:00:00Z");
    private final Campaign campaign = new Campaign(UUID.randomUUID(), 1, 1000, 100, 2, start, start.plusSeconds(60));

    @Test
    void startInclusiveEndExclusive() {
        assertDoesNotThrow(() -> campaign.checkAvailability(start, 1, 0, 0));
        assertThrows(AppException.class, () -> campaign.checkAvailability(start.minusNanos(1), 1, 0, 0));
        assertThrows(AppException.class, () -> campaign.checkAvailability(start.plusSeconds(60), 1, 0, 0));
    }

    @Test
    void enforcesBothLimitsIncludingAlreadyHeldUnits() {
        assertThrows(AppException.class, () -> campaign.checkAvailability(start, 2, 99, 0));
        assertThrows(AppException.class, () -> campaign.checkAvailability(start, 1, 50, 2));
        assertDoesNotThrow(() -> campaign.checkAvailability(start, 1, 99, 1));
    }

    @Test
    void rejectsMoneyOverflowAndInvalidWindow() {
        assertThrows(AppException.class, () -> new Campaign(UUID.randomUUID(), 1, Long.MAX_VALUE, 10, 2,
                start, start.plusSeconds(1)));
        assertThrows(AppException.class, () -> new Campaign(UUID.randomUUID(), 1, 1, 10, 2, start, start));
    }
}
