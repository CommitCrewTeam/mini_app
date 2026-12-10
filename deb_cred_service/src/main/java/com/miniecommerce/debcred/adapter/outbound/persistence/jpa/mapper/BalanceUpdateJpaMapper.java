package com.miniecommerce.debcred.adapter.outbound.persistence.jpa.mapper;

import com.miniecommerce.debcred.adapter.outbound.persistence.jpa.entity.BalanceUpdateEntryJpaEntity;
import com.miniecommerce.debcred.adapter.outbound.persistence.jpa.entity.BalanceUpdateImportJpaEntity;
import com.miniecommerce.debcred.domain.BalanceUpdateEntry;
import com.miniecommerce.debcred.domain.BalanceUpdateImport;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateEntryStatus;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateImportStatus;
import com.miniecommerce.debcred.domain.enums.Direction;
import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.Named;

@Mapper(componentModel = "spring", injectionStrategy = InjectionStrategy.CONSTRUCTOR)
public interface BalanceUpdateJpaMapper {

    @Mapping(target = "status", qualifiedByName = "toImportStatus")
    BalanceUpdateImport toDomain(BalanceUpdateImportJpaEntity entity);

    @Mapping(target = "status", qualifiedByName = "importStatusName")
    BalanceUpdateImportJpaEntity toEntity(BalanceUpdateImport domain);

    @Mapping(target = "status", qualifiedByName = "toEntryStatus")
    @Mapping(target = "direction", qualifiedByName = "toDirection")
    BalanceUpdateEntry toDomain(BalanceUpdateEntryJpaEntity entity);

    @Mapping(target = "importId", expression = "java(importId != null ? importId : domain.getImportId())")
    @Mapping(target = "status", source = "domain.status", qualifiedByName = "entryStatusName")
    @Mapping(target = "direction", source = "domain.direction", qualifiedByName = "directionName")
    BalanceUpdateEntryJpaEntity toEntity(Long importId, BalanceUpdateEntry domain);

    @Named("toImportStatus")
    default BalanceUpdateImportStatus toImportStatus(String value) {
        return BalanceUpdateImportStatus.valueOf(value);
    }

    @Named("importStatusName")
    default String importStatusName(BalanceUpdateImportStatus value) {
        return value.name();
    }

    @Named("toEntryStatus")
    default BalanceUpdateEntryStatus toEntryStatus(String value) {
        return BalanceUpdateEntryStatus.valueOf(value);
    }

    @Named("entryStatusName")
    default String entryStatusName(BalanceUpdateEntryStatus value) {
        return value.name();
    }

    @Named("toDirection")
    default Direction toDirection(String value) {
        return value == null ? null : Direction.valueOf(value);
    }

    @Named("directionName")
    default String directionName(Direction value) {
        return value == null ? null : value.name();
    }
}
