package com.miniecommerce.auth.app.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.miniecommerce.auth.app.port.inbound.ListUsersUseCase;
import com.miniecommerce.auth.app.port.outbound.persistence.AuthRepositoryPort;
import com.miniecommerce.auth.app.result.AuthUserResult;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class ListUsersService implements ListUsersUseCase {

    private final AuthRepositoryPort authRepository;

    @Override
    @Transactional(readOnly = true)
    public List<AuthUserResult> listUsers() {
        return authRepository.findAll().stream()
                .map(auth -> new AuthUserResult(auth.id(), auth.username(), auth.active(), auth.roles()))
                .toList();
    }
}
