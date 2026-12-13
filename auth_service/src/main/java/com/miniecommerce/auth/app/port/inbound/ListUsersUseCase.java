package com.miniecommerce.auth.app.port.inbound;

import java.util.List;

import com.miniecommerce.auth.app.result.AuthUserResult;

public interface ListUsersUseCase {
    List<AuthUserResult> listUsers();
}
