package com.miniecommerce.partner.strategy;

import com.miniecommerce.partner.domain.PartnerType;
import com.miniecommerce.partner.dto.PartnerRequest;
import com.miniecommerce.partner.dto.PartnerResult;

/**
 * Strategy contract: one {@code process} method, chosen at runtime by partner code.
 */
public interface PartnerStrategy {
    String code();

    String displayName();

    PartnerType type();

    PartnerResult process(PartnerRequest request);
}
