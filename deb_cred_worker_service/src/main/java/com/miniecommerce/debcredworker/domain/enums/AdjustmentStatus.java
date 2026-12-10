package com.miniecommerce.debcredworker.domain.enums;

public enum AdjustmentStatus {
    PENDING,
    APPLIED,
    REJECTED,
    FAILED;

    public static AdjustmentStatus from(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return valueOf(value.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException error) {
            return null;
        }
    }

    public boolean isTerminal() {
        return this == APPLIED || this == REJECTED;
    }
}
