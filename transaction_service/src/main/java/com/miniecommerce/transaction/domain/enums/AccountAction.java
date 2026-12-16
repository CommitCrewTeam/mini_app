package com.miniecommerce.transaction.domain.enums;

import java.util.Locale;

public enum AccountAction {
    HOLD,
    POST,
    RELEASE;

    public String suffix() {
        return name().toLowerCase(Locale.ROOT);
    }
}
