package com.miniecommerce.debcred.domain;

import com.miniecommerce.common.keys.KeyGenerator;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.AccountBalanceSnapshot;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateSourceRow;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateEntryStatus;
import com.miniecommerce.debcred.domain.enums.Direction;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class BalanceUpdateEntry {

    private static final List<BalanceUpdateEntryStatus> APPROVABLE_STATUSES =
            List.of(BalanceUpdateEntryStatus.VALID, BalanceUpdateEntryStatus.WARNING);

    public static final String INSERT_IMPORTED_ENTRY = """
            INSERT INTO balance_update_entry
                (import_id, row_number, account_id, direction, amount, currency,
                 fake_key, match_version, status, error_message)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private Long id;
    /**
     * Optimistic-lock version of the entry row itself; not the account_balance version.
     */
    private Long version;
    private Long importId;
    private long rowNumber;
    private Long accountId;
    private Direction direction;
    private Long amount;
    private String currency;
    /**
     * Fake key used only to exercise full-file duplicate detection: it is derived from the row
     * content, so two identical rows get the same key and can be flagged by validation. It is
     * NOT a real business key.
     */
    private String fakeKey;
    /**
     * account_balance.version observed at upload; approval compares the live value against it.
     */
    private Long matchVersion;
    private BalanceUpdateEntryStatus status;
    private String errorMessage;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public BalanceUpdateEntry() {
    }

    public BalanceUpdateEntry(Long id, Long version, Long importId, long rowNumber, Long accountId,
                              Direction direction, Long amount, String currency, String fakeKey, Long matchVersion,
                              BalanceUpdateEntryStatus status, String errorMessage, OffsetDateTime createdAt,
                              OffsetDateTime updatedAt) {
        this.id = id;
        this.version = version;
        this.importId = importId;
        this.rowNumber = rowNumber;
        this.accountId = accountId;
        this.direction = direction;
        this.amount = amount;
        this.currency = currency;
        this.fakeKey = fakeKey;
        this.matchVersion = matchVersion;
        this.status = status;
        this.errorMessage = errorMessage;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    /**
     * Parses one CSV row into an entry; unparseable rows stay INVALID with a readable reason.
     */
    public static BalanceUpdateEntry fromRow(long rowNumber, BalanceUpdateSourceRow row) {
        if (row.parseError() != null && !row.parseError().isBlank()) {
            return invalidRow(rowNumber, row.parseError());
        }
        Long accountId;
        try {
            accountId = row.accountId() == null || row.accountId().isBlank()
                    ? null
                    : Long.valueOf(row.accountId().trim());
        } catch (NumberFormatException error) {
            return invalidRow(rowNumber, "account_id must be a valid number");
        }
        Direction direction = Direction.from(row.direction());
        Long amount = parseAmount(row.amount());
        String currency = normalizeCurrency(row.currency());

        String error = null;
        if (accountId == null) {
            error = "account_id is required";
        } else if (direction == null) {
            error = "direction must be DEBIT or CREDIT";
        } else if (amount == null || amount <= 0) {
            error = "amount must be a positive integer";
        } else if (currency == null) {
            error = "currency must be a 3-letter code";
        }
        OffsetDateTime now = OffsetDateTime.now();
        return new BalanceUpdateEntry(null, null, null, rowNumber, accountId, direction, amount, currency,
                fakeKey(rowNumber, accountId, direction, amount, currency),
                null, error == null ? BalanceUpdateEntryStatus.VALID : BalanceUpdateEntryStatus.INVALID,
                error, now, now);
    }

    private static BalanceUpdateEntry invalidRow(long rowNumber, String error) {
        OffsetDateTime now = OffsetDateTime.now();
        return new BalanceUpdateEntry(null, null, null, rowNumber, null, null, null, null,
                "row-" + rowNumber, null, BalanceUpdateEntryStatus.INVALID, error, now, now);
    }

    /**
     * Deterministic fake key built from the physical line number the reader counted plus the
     * parsed row content. Including the line number makes every uploaded row unique, which keeps
     * otherwise-identical rows from being reported as duplicates.
     *
     * <p>Rows that did not parse fall back to a row-based key; they are already INVALID, so they
     * only need to stay non-null and collision-free.
     */
    private static String fakeKey(long rowNumber, Long accountId, Direction direction, Long amount,
                                  String currency) {
        if (accountId == null || direction == null || amount == null || currency == null) {
            return "row-" + rowNumber;
        }
        return KeyGenerator.generate(
                () -> rowNumber + "|" + accountId + "|" + direction + "|" + amount + "|" + currency);
    }

    /**
     * Upload-time validation. Duplicate fake_key detection is done per chunk against the rows
     * already persisted; the account service batch lookup is the only account check (a missing
     * account is INVALID). Rows already INVALID from parsing keep their parse error.
     */
    public void validateForImport(boolean duplicateKey, AccountBalanceSnapshot snapshot) {
        if (status == BalanceUpdateEntryStatus.INVALID && errorMessage != null) {
            return;
        }
        if (duplicateKey) {
            markInvalid("Duplicate fake_key in import");
            return;
        }
        if (snapshot == null) {
            markInvalid("Account not found");
            return;
        }
        if (!snapshot.currency().equals(currency)) {
            markInvalid("Currency does not match account (" + snapshot.currency() + ")");
            return;
        }
        this.matchVersion = snapshot.version();
        this.status = BalanceUpdateEntryStatus.VALID;
        this.errorMessage = null;
    }

    /**
     * Approval-time re-check. The live version is compared against the upload baseline; a changed
     * version is a WARNING that requires explicit confirmation. Missing accounts/currency changes
     * are INVALID and stop the whole approval.
     */
    public void validateForApproval(AccountBalanceSnapshot snapshot) {
        if (!APPROVABLE_STATUSES.contains(status)) {
            return;
        }
        if (snapshot == null) {
            markInvalid("Account not found at approval");
            return;
        }
        if (!snapshot.currency().equals(currency)) {
            markInvalid("Currency does not match account at approval (" + snapshot.currency() + ")");
            return;
        }
        if (matchVersion == null) {
            this.matchVersion = snapshot.version();
            this.status = BalanceUpdateEntryStatus.VALID;
            this.errorMessage = null;
        } else if (!matchVersion.equals(snapshot.version())) {
            this.status = BalanceUpdateEntryStatus.WARNING;
            this.errorMessage = "Balance changed since upload (version " + matchVersion + " -> "
                    + snapshot.version() + ")";
        } else {
            this.status = BalanceUpdateEntryStatus.VALID;
            this.errorMessage = null;
        }
    }

    public void markQueued() {
        if (!APPROVABLE_STATUSES.contains(status)) {
            throw new IllegalStateException("Entry is not approvable: " + status);
        }
        this.status = BalanceUpdateEntryStatus.QUEUED;
    }

    public void markInvalid(String error) {
        this.status = BalanceUpdateEntryStatus.INVALID;
        this.errorMessage = error;
    }

    public static List<BalanceUpdateEntryStatus> approvableStatuses() {
        return APPROVABLE_STATUSES;
    }

    private static Long parseAmount(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Long.valueOf(raw.trim());
        } catch (NumberFormatException error) {
            return null;
        }
    }

    private static String normalizeCurrency(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String currency = raw.trim().toUpperCase(Locale.ROOT);
        return currency.matches("[A-Z]{3}") ? currency : null;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }

    public Long getImportId() {
        return importId;
    }

    public void setImportId(Long importId) {
        this.importId = importId;
    }

    public long getRowNumber() {
        return rowNumber;
    }

    public void setRowNumber(long rowNumber) {
        this.rowNumber = rowNumber;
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

    public String getFakeKey() {
        return fakeKey;
    }

    public void setFakeKey(String fakeKey) {
        this.fakeKey = fakeKey;
    }

    public Long getMatchVersion() {
        return matchVersion;
    }

    public void setMatchVersion(Long matchVersion) {
        this.matchVersion = matchVersion;
    }

    public BalanceUpdateEntryStatus getStatus() {
        return status;
    }

    public void setStatus(BalanceUpdateEntryStatus status) {
        this.status = status;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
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

    /**
     * Kept for readability where a set of statuses is needed.
     */
    public static Set<BalanceUpdateEntryStatus> approvableStatusSet() {
        return Set.copyOf(APPROVABLE_STATUSES);
    }
}
