package com.miniecommerce.auth.domain.enums;

import java.util.Locale;

public enum HoldStatus {
    HOLD_PENDING,
    HELD,
    POSTED,
    RELEASED,
    REJECTED,
    POST_REJECTED,
    RELEASE_REJECTED;

    public static HoldStatus expectedFor(AccountAction action) {
        return action == AccountAction.HOLD ? HOLD_PENDING : HELD;
    }

    public static HoldStatus rejectedFor(AccountAction action) {
        return switch (action) {
            case HOLD -> REJECTED;
            case POST -> POST_REJECTED;
            case RELEASE -> RELEASE_REJECTED;
        };
    }

    public static HoldStatus from(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return valueOf(value.trim().toUpperCase(Locale.ROOT));
    }
}
