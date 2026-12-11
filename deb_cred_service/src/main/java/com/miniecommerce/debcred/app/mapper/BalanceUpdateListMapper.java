package com.miniecommerce.debcred.app.mapper;

import com.miniecommerce.debcred.domain.BalanceUpdateImport;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateListItem;
import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;

@Mapper(componentModel = "spring", injectionStrategy = InjectionStrategy.CONSTRUCTOR)
public interface BalanceUpdateListMapper {

    BalanceUpdateListItem toListItem(BalanceUpdateImport balanceImport);
}
