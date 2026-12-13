package com.miniecommerce.partner.exception;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Raised when a request asks for a partner that has no registered strategy.
 */
public class UnknownPartnerException extends RuntimeException {
    private final String partnerType;
    private final String code;
    private final Set<String> supported;

    public UnknownPartnerException(String partnerType, String code, Collection<String> supported) {
        super(
                "Unknown "
                        + partnerType
                        + " partner '"
                        + code
                        + "'. Supported: "
                        + String.join(", ", supported));
        this.partnerType = partnerType;
        this.code = code;
        this.supported = new LinkedHashSet<>(supported);
    }

    public String partnerType() {
        return partnerType;
    }

    public String code() {
        return code;
    }

    public Set<String> supported() {
        return Set.copyOf(supported);
    }
}
