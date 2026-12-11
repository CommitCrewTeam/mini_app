package com.miniecommerce.debcred.app.port.outbound;

import com.miniecommerce.common.query.Filter;
import com.miniecommerce.debcred.domain.BalanceUpdateImport;
import java.util.List;
import java.util.Optional;

public interface BalanceUpdateImportRepositoryPort {

    BalanceUpdateImport save(BalanceUpdateImport balanceUpdateImport);

    Optional<BalanceUpdateImport> findById(Long id);

    List<BalanceUpdateImport> findPage(List<Filter> filters, int page, int size);

    long count(List<Filter> filters);
}
