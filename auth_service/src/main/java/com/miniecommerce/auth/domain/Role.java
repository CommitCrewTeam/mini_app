package com.miniecommerce.auth.domain;


/**
 * A named collection of permissions used by the authorization layer. Examples: ROLE_ADMIN and
 * ROLE_CUSTOMER.
 */
public record Role(Long id,
        String code,
        String name,
        String description,
        boolean active) {

    public Role activate() {
        return new Role(id, code, name, description, true);
    }

    public Role deactivate() {
        return new Role(id, code, name, description, false);
    }
}
