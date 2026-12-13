package com.miniecommerce.debcred.app.port.outbound;

import com.miniecommerce.debcred.domain.BalanceUpdatePojo.AccountBalanceSnapshot;

import java.util.Collection;
import java.util.Map;

public interface AccountBalanceQueryPort {

    /**
     * Returns snapshots keyed by account id; missing accounts are simply absent from the map.
     */
    Map<Long, AccountBalanceSnapshot> findByAccountIds(Collection<Long> accountIds);
}
