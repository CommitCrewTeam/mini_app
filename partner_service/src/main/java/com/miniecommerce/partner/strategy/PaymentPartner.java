package com.miniecommerce.partner.strategy;

import com.miniecommerce.partner.domain.PartnerType;

/**
 * Strategy cho thanh toán: VNPAY, MOMO, ...
 */
public interface PaymentPartner extends PartnerStrategy {
    @Override
    default PartnerType type() {
        return PartnerType.PAYMENT;
    }
}
