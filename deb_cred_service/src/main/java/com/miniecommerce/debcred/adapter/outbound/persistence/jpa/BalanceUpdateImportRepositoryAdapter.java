package com.miniecommerce.debcred.adapter.outbound.persistence.jpa;

import com.miniecommerce.common.query.Filter;
import com.miniecommerce.common.query.JpaFilterSpecification;
import com.miniecommerce.debcred.adapter.outbound.persistence.jdbc.BalanceUpdateImportJdbcRepository;
import com.miniecommerce.debcred.adapter.outbound.persistence.jpa.mapper.BalanceUpdateJpaMapper;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateImportRepositoryPort;
import com.miniecommerce.debcred.domain.BalanceUpdateImport;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalOutcome;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;

@Repository
public class BalanceUpdateImportRepositoryAdapter implements BalanceUpdateImportRepositoryPort {

    private static final Map<String, Class<?>> FIELD_TYPES = Map.ofEntries(
            Map.entry("id", Long.class),
            Map.entry("uploadFileName", String.class),
            Map.entry("status", String.class),
            Map.entry("version", Long.class),
            Map.entry("error", String.class),
            Map.entry("createdAt", OffsetDateTime.class),
            Map.entry("updatedAt", OffsetDateTime.class));

    private final BalanceUpdateImportJpaRepository repository;
    private final BalanceUpdateImportJdbcRepository jdbcRepository;
    private final BalanceUpdateJpaMapper mapper;

    public BalanceUpdateImportRepositoryAdapter(BalanceUpdateImportJpaRepository repository,
                                                BalanceUpdateImportJdbcRepository jdbcRepository, BalanceUpdateJpaMapper mapper) {
        this.repository = repository;
        this.jdbcRepository = jdbcRepository;
        this.mapper = mapper;
    }

    @Override
    public BalanceUpdateImport save(BalanceUpdateImport balanceUpdateImport) {
        return mapper.toDomain(repository.save(mapper.toEntity(balanceUpdateImport)));
    }

    @Override
    public boolean claimForValidation(Long id) {
        return jdbcRepository.claimImportForValidation(id) == 1;
    }

    @Override
    public void markUploadFailed(Long id, String error) {
        jdbcRepository.markUploadFailed(id, error);
    }

    @Override
    public boolean markValidationFailedIfInProgress(Long id, String error) {
        return jdbcRepository.markValidationFailedIfInProgress(id, error) == 1;
    }

    @Override
    public void finishValidation(Long id) {
        jdbcRepository.finishValidation(id);
    }

    @Override
    public boolean claimImportForApproval(BalanceUpdateImport header) {
        return jdbcRepository.claimImportForApproval(header.getId(), header.getVersion()) == 1;
    }

    @Override
    public void recordApprovalError(Long id, String error) {
        jdbcRepository.recordApprovalError(id, error);
    }

    @Override
    public Optional<BalanceUpdateApprovalOutcome> finishApproval(Long id) {
        return jdbcRepository.finishApproval(id);
    }

    @Override
    public Optional<BalanceUpdateImport> findById(Long id) {
        return repository.findById(id).map(mapper::toDomain);
    }

    @Override
    public List<BalanceUpdateImport> findPage(List<Filter> filters, int page, int size) {
        Sort sort = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));
        return repository.findAll(JpaFilterSpecification.from(filters, FIELD_TYPES),
                        PageRequest.of(page, size, sort)).stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public long count(List<Filter> filters) {
        return repository.count(JpaFilterSpecification.from(filters, FIELD_TYPES));
    }
}
