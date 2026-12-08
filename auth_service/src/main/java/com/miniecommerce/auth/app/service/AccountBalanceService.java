package com.miniecommerce.auth.app.service;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.auth.adapter.outbound.persistence.AccountBalanceEntity;
import com.miniecommerce.auth.adapter.outbound.persistence.AccountBalanceJpaRepository;
import com.miniecommerce.auth.adapter.outbound.persistence.AccountInboxJpaRepository;
import com.miniecommerce.auth.adapter.outbound.persistence.LedgerHoldEntity;
import com.miniecommerce.auth.adapter.outbound.persistence.LedgerHoldJpaRepository;
import com.miniecommerce.auth.adapter.outbound.persistence.LedgerOperationEntity;
import com.miniecommerce.auth.adapter.outbound.persistence.LedgerOperationJpaRepository;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountCommand;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountReply;
import com.miniecommerce.common.anotation.flow.FlowStep;

@Service
public class AccountBalanceService {
  private final AccountInboxJpaRepository accountInbox;
  private final LedgerHoldJpaRepository ledgerHolds;
  private final LedgerOperationJpaRepository ledgerOperations;
  private final AccountBalanceJpaRepository accountBalances;
  private final AccountJournalService journal;
  private final ObjectMapper mapper;

  public AccountBalanceService(
      AccountInboxJpaRepository accountInbox,
      LedgerHoldJpaRepository ledgerHolds,
      LedgerOperationJpaRepository ledgerOperations,
      AccountBalanceJpaRepository accountBalances,
      ObjectMapper mapper,
      AccountJournalService journal) {
    this.accountInbox = accountInbox;
    this.ledgerHolds = ledgerHolds;
    this.ledgerOperations = ledgerOperations;
    this.accountBalances = accountBalances;
    this.journal = journal;
    this.mapper = mapper;
  }

  @Transactional
  @FlowStep(flow = "place_order", id = "auth.balance_command")
  public AccountReply executeBalanceCommand(AccountCommand command) {
    command.validate();
    int inserted = accountInbox.insertIfAbsent(command.messageId(), command.operationKey(), command.fingerprint());
    if (inserted == 0) {
      List<String> fingerprints = accountInbox.findFingerprints(command.messageId(), command.operationKey());
      if (fingerprints.isEmpty() || fingerprints.stream().anyMatch(value -> !value.equals(command.fingerprint()))) {
        throw new IllegalArgumentException("Account command idempotency conflict");
      }
      String response = accountInbox.findByOperationKey(command.operationKey())
          .map(inbox -> inbox.getResponse())
          .orElse(null);
      try {
        return mapper.readValue(response, AccountReply.class);
      } catch (JsonProcessingException error) {
        throw new IllegalStateException("Invalid stored account reply", error);
      }
    }

    if ("HOLD".equals(command.action())) {
      ledgerHolds.insertIfAbsent(command.holdId(), command.referenceId(), command.sourceAccount(),
          command.settlementAccount(), command.amount(), command.currency());
    }

    LedgerHoldEntity hold = ledgerHolds.findByIdForUpdate(command.holdId()).orElse(null);
    if (hold == null) {
      return storeCommandResult(command, false, "HOLD_NOT_FOUND", null, null, null);
    }
    if (!matches(hold, command)) {
      return storeCommandResult(command, false, "HOLD_PAYLOAD_CONFLICT", null, null, null);
    }
    String expected = "HOLD".equals(command.action()) ? "HOLD_PENDING" : "HELD";
    if (!expected.equals(hold.getStatus())) {
      return storeCommandResult(command, false, "HOLD_STATE_CONFLICT", null, null, null);
    }

    // Lock hold first, then both balances in account-ID order.
    Map<Long, AccountBalanceEntity> balances = accountBalances
        .findForUpdateByAccountIdIn(List.of(command.sourceAccount(), command.settlementAccount()))
        .stream()
        .collect(Collectors.toMap(AccountBalanceEntity::getAccountId, Function.identity()));
    AccountBalanceEntity source = balances.get(command.sourceAccount());
    AccountBalanceEntity settlement = balances.get(command.settlementAccount());
    boolean release = "RELEASE".equals(command.action());
    if (source == null
        || !source.getCurrency().trim().equals(command.currency())
        || (!release && (settlement == null || !settlement.getCurrency().trim().equals(command.currency())))) {
      return rejectBalanceCommand(command, "ACCOUNT_OR_CURRENCY_INVALID");
    }
    if ("HOLD".equals(command.action()) && source.getBalance() - source.getHeldAmount() < command.amount()) {
      return rejectBalanceCommand(command, "INSUFFICIENT_FUNDS");
    }
    if (!"HOLD".equals(command.action()) && source.getHeldAmount() < command.amount()) {
      return rejectBalanceCommand(command, "HELD_BALANCE_MISMATCH");
    }

    long sourceAfter = source.getBalance();
    Long settlementAfter = settlement == null ? null : settlement.getBalance();
    UUID transactionId = null;
    String status;
    switch (command.action()) {
      case "HOLD" -> {
        accountBalances.holdAmount(command.sourceAccount(), command.amount());
        status = "HELD";
      }
      case "POST" -> {
        try {
          settlementAfter = Math.addExact(settlement.getBalance(), command.amount());
        } catch (ArithmeticException overflow) {
          return rejectBalanceCommand(command, "BALANCE_OVERFLOW");
        }
        sourceAfter = Math.subtractExact(source.getBalance(), command.amount());
        accountBalances.postDebit(command.sourceAccount(), sourceAfter, command.amount());
        accountBalances.credit(command.settlementAccount(), settlementAfter);
        transactionId = UUID.randomUUID();
        journal.recordTransferEntries(transactionId, command, sourceAfter, settlementAfter);
        status = "POSTED";
      }
      case "RELEASE" -> {
        accountBalances.releaseAmount(command.sourceAccount(), command.amount());
        status = "RELEASED";
      }
      default -> throw new IllegalArgumentException("Unsupported account action");
    }

    ledgerHolds.updateStatus(command.holdId(), status, transactionId);
    recordBalanceOperation(command, true);
    return storeCommandResult(command, true, null, sourceAfter, settlementAfter,
        transactionId == null ? null : transactionId.toString());
  }

  private AccountReply rejectBalanceCommand(AccountCommand command, String reason) {
    String status = "HOLD".equals(command.action()) ? "REJECTED" : command.action() + "_REJECTED";
    ledgerHolds.reject(command.holdId(), status, reason);
    recordBalanceOperation(command, false);
    return storeCommandResult(command, false, reason, null, null, null);
  }

  private void recordBalanceOperation(AccountCommand command, boolean success) {
    ledgerOperations.save(LedgerOperationEntity.builder()
        .operationKey(command.operationKey())
        .holdId(command.holdId())
        .messageId(command.messageId())
        .action(command.action())
        .status(success ? "SUCCEEDED" : "REJECTED")
        .build());
  }

  private AccountReply storeCommandResult(
      AccountCommand command,
      boolean success,
      String reason,
      Long source,
      Long settlement,
      String transactionId) {
    String id = UUID.randomUUID().toString();
    AccountReply reply = new AccountReply(id, command.messageId(), command.operationKey(), command.holdId(),
        command.action(), success, reason, source, settlement, 1, command, transactionId);
    try {
      accountInbox.updateResponse(command.operationKey(), mapper.writeValueAsString(reply));
    } catch (JsonProcessingException error) {
      throw new IllegalStateException("Cannot store account reply", error);
    }
    return reply;
  }

  private boolean matches(LedgerHoldEntity hold, AccountCommand c) {
    return hold.getReferenceId().equals(c.referenceId())
        && hold.getAccountId().equals(c.sourceAccount())
        && hold.getSettlementAccount().equals(c.settlementAccount())
        && hold.getAmount() == c.amount()
        && hold.getCurrency().equals(c.currency());
  }
}
