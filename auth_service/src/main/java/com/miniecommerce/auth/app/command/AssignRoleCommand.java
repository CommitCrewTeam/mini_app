package com.miniecommerce.auth.app.command;


public record AssignRoleCommand(Long userId,
        String roleCode) {
}
