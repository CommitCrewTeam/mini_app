package com.miniecommerce.auth.app.port.outbound.persistence;

import java.util.List;
import java.util.Map;

import com.miniecommerce.auth.domain.LedgerPojo.BalanceSnapshot;

public interface AccountBalancePort {
  Map<Long, BalanceSnapshot> findForUpdateByAccountIdIn(List<Long> accountIds);

  int holdAmount(Long accountId, long amount);

  int postDebit(Long accountId, long balance, long amount);

  int credit(Long accountId, long balance);

  int releaseAmount(Long accountId, long amount);
}
