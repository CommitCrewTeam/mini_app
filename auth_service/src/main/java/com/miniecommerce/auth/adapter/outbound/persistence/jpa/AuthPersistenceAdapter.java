package com.miniecommerce.auth.adapter.outbound.persistence.jpa;

import java.util.List;
import java.util.Optional;

import com.miniecommerce.auth.adapter.outbound.persistence.jpa.entity.auth.AuthEntity;
import com.miniecommerce.auth.adapter.outbound.persistence.jpa.entity.ledger.AccountBalanceEntity;
import com.miniecommerce.auth.adapter.outbound.persistence.jpa.mapper.AuthEntityMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.miniecommerce.auth.app.port.outbound.persistence.AuthRepositoryPort;
import com.miniecommerce.auth.domain.Auth;
import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;

@Component
public class AuthPersistenceAdapter implements AuthRepositoryPort {

    private final AuthJpaRepository repository;
    private final AuthEntityMapper mapper;
    private final AccountBalanceJpaRepository balanceRepository;
    private final String currency;

    public AuthPersistenceAdapter(
            AuthJpaRepository repository,
            AuthEntityMapper mapper,
            AccountBalanceJpaRepository balanceRepository,
            @Value("${app.account.currency:VND}") String currency) {
        this.repository = repository;
        this.mapper = mapper;
        this.balanceRepository = balanceRepository;
        this.currency = currency;
    }

    @Override
    public boolean existsByUsername(String username) {
        return repository.existsByUsername(username);
    }

    @Override
    public Optional<Auth> findByUsername(String username) {
        return repository.findByUsername(username).map(mapper::toDomain);
    }

    @Override
    @Transactional
    public Auth save(Auth auth) {
        try {
            boolean isNew = auth.id() == null;
            AuthEntity saved = repository.saveAndFlush(mapper.toEntity(auth));
            if (isNew) {
                balanceRepository.save(
                        AccountBalanceEntity.builder()
                                .accountId(saved.getId())
                                .currency(currency)
                                .balance(0L)
                                .build());
            }
            return mapper.toDomain(saved);
        } catch (DataIntegrityViolationException ex) {
            throw new AppException(ErrorCode.CONFLICT, "Username already exists");
        }
    }

    @Override
    public Optional<Auth> findById(Long id) {
        return repository.findById(id).map(mapper::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Auth> findAll() {
        return repository.findAll().stream().map(mapper::toDomain).toList();
    }
}
