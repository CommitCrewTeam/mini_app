package com.miniecommerce.debcredworker.domain.enums;

public enum Direction {
    DEBIT,
    CREDIT;

    public static Direction from(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return valueOf(value.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException error) {
            return null;
        }
    }
}
