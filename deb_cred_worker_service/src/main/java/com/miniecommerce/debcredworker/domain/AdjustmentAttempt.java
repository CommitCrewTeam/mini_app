package com.miniecommerce.debcredworker.domain;

import com.miniecommerce.debcredworker.domain.DebCredWorkerPojo.AdjustmentAttemptView;
import com.miniecommerce.debcredworker.domain.enums.AdjustmentStatus;
import com.miniecommerce.debcredworker.domain.enums.Direction;

import java.time.OffsetDateTime;

/**
 * Local record of what happened to one coordinated entry.
 */
public class AdjustmentAttempt {

    private Long entryId;
    private Long version;
    private String messageId;
    private Long importId;
    private Long accountId;
    private Direction direction;
    private Long amount;
    private String currency;
    private AdjustmentStatus status;
    private String failureCode;
    private Long balanceAfter;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public AdjustmentAttempt() {
    }

    public AdjustmentAttempt(Long entryId, Long version, String messageId, Long importId, Long accountId,
                             Direction direction, Long amount, String currency, AdjustmentStatus status, String failureCode,
                             Long balanceAfter, OffsetDateTime createdAt, OffsetDateTime updatedAt) {
        this.entryId = entryId;
        this.version = version;
        this.messageId = messageId;
        this.importId = importId;
        this.accountId = accountId;
        this.direction = direction;
        this.amount = amount;
        this.currency = currency;
        this.status = status;
        this.failureCode = failureCode;
        this.balanceAfter = balanceAfter;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    /**
     * Only APPLIED and REJECTED are final; FAILED rows are overwritten by a retry.
     */
    public boolean isTerminal() {
        return status != null && status.isTerminal();
    }

    public AdjustmentAttemptView toView() {
        return new AdjustmentAttemptView(entryId, importId, accountId, direction, amount, currency,
                status, failureCode, balanceAfter, createdAt, updatedAt);
    }

    public Long getEntryId() {
        return entryId;
    }

    public void setEntryId(Long entryId) {
        this.entryId = entryId;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }

    public String getMessageId() {
        return messageId;
    }

    public void setMessageId(String messageId) {
        this.messageId = messageId;
    }

    public Long getImportId() {
        return importId;
    }

    public void setImportId(Long importId) {
        this.importId = importId;
    }

    public Long getAccountId() {
        return accountId;
    }

    public void setAccountId(Long accountId) {
        this.accountId = accountId;
    }

    public Direction getDirection() {
        return direction;
    }

    public void setDirection(Direction direction) {
        this.direction = direction;
    }

    public Long getAmount() {
        return amount;
    }

    public void setAmount(Long amount) {
        this.amount = amount;
    }

    public String getCurrency() {
        return currency;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public AdjustmentStatus getStatus() {
        return status;
    }

    public void setStatus(AdjustmentStatus status) {
        this.status = status;
    }

    public String getFailureCode() {
        return failureCode;
    }

    public void setFailureCode(String failureCode) {
        this.failureCode = failureCode;
    }

    public Long getBalanceAfter() {
        return balanceAfter;
    }

    public void setBalanceAfter(Long balanceAfter) {
        this.balanceAfter = balanceAfter;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(OffsetDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
