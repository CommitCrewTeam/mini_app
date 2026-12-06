package com.miniecommerce.auth.app.result;

import java.util.Set;
import java.util.UUID;

public record AuthUserResult(UUID id, String username, boolean active, Set<String> roles) {}
