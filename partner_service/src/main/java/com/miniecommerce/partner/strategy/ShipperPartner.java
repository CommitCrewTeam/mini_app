package com.miniecommerce.partner.strategy;

import com.miniecommerce.partner.domain.PartnerType;

/**
 * Strategy cho vận chuyển: GHN, GHTK, ...
 */
public interface ShipperPartner extends PartnerStrategy {
    @Override
    default PartnerType type() {
        return PartnerType.SHIPPING;
    }
}
