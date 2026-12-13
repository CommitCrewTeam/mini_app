package com.miniecommerce.auth.app.port.outbound.persistence;

import java.util.Optional;
import java.util.UUID;

import com.miniecommerce.auth.domain.LedgerPojo.HoldSnapshot;

public interface LedgerHoldPort {
    int insertIfAbsent(
            String id,
            String referenceId,
            Long accountId,
            Long settlementAccount,
            long amount,
            String currency);

    Optional<HoldSnapshot> findForUpdate(String id);

    int updateStatus(String id, String status, UUID ledgerTxnId);

    int reject(String id, String status, String failureCode);
}
