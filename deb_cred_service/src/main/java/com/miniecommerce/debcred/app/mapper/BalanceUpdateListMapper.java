package com.miniecommerce.debcred.app.mapper;

import com.miniecommerce.debcred.domain.BalanceUpdateImport;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalSummary;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateListItem;
import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring", injectionStrategy = InjectionStrategy.CONSTRUCTOR)
public interface BalanceUpdateListMapper {

    @Mapping(target = "totalCount", source = "summary.totalEntries")
    @Mapping(target = "validCount", source = "summary.validEntries")
    @Mapping(target = "warningCount", source = "summary.warningEntries")
    @Mapping(target = "invalidCount", source = "summary.invalidEntries")
    BalanceUpdateListItem toListItem(BalanceUpdateImport balanceImport,
                                     BalanceUpdateApprovalSummary summary);
}
