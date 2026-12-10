package com.miniecommerce.debcred.app.mapper;

import com.miniecommerce.debcred.domain.BalanceUpdateImport;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateListItem;
import org.springframework.stereotype.Component;

@Component
public class BalanceUpdateListMapper {

    public BalanceUpdateListItem toListItem(BalanceUpdateImport balanceImport) {
        return new BalanceUpdateListItem(
                balanceImport.getId(),
                balanceImport.getUploadFileName(),
                balanceImport.getStatus(),
                balanceImport.getVersion(),
                balanceImport.getTotalCount(),
                balanceImport.getValidCount(),
                balanceImport.getWarningCount(),
                balanceImport.getInvalidCount(),
                balanceImport.getError(),
                balanceImport.getCreatedAt(),
                balanceImport.getUpdatedAt());
    }
}
