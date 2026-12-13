package com.miniecommerce.auth.app.command;

public record RegisterCommand(String username,
        String rawPassword) {
}
