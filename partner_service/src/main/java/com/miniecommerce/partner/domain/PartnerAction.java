package com.miniecommerce.partner.domain;

/**
 * What the caller wants a partner to do. The action also says payment or shipping.
 */
public enum PartnerAction {
    AUTHORIZE,
    CAPTURE,
    CREATE,
    TRACK,
    CANCEL;

    public PartnerType type() {
        return this == AUTHORIZE || this == CAPTURE ? PartnerType.PAYMENT : PartnerType.SHIPPING;
    }

    /**
     * Payment operations reply immediately and deliver the real result by callback.
     */
    public boolean async() {
        return this == AUTHORIZE || this == CAPTURE;
    }

    public String operation() {
        return switch (this) {
            case AUTHORIZE -> "AUTHORIZATION";
            case CAPTURE -> "CAPTURE";
            default -> name();
        };
    }
}
