package com.miniecommerce.auth.app.result;

import java.util.Set;

public record AuthUserResult(Long id,
        String username,
        boolean active,
        Set<String> roles) {
}
