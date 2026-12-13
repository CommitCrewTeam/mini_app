package com.miniecommerce.debcred.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.miniecommerce.debcred.domain.BalanceUpdatePojo.AccountBalanceSnapshot;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateSourceRow;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateEntryStatus;

import java.time.Instant;

import org.junit.jupiter.api.Test;

class BalanceUpdateEntryTest {

    @Test
    void identicalContentOnDifferentLinesGetsDifferentFakeKeys() {
        var first = BalanceUpdateEntry.fromRow(2,
                new BalanceUpdateSourceRow(2, "42", "CREDIT", "100", "USD", null, false));
        var second = BalanceUpdateEntry.fromRow(3,
                new BalanceUpdateSourceRow(3, " 42 ", " credit ", " 100 ", "usd", null, false));

        assertNotNull(first.getFakeKey());
        assertNotEquals(first.getFakeKey(), second.getFakeKey());
    }

    @Test
    void differentRowsGetDifferentFakeKeys() {
        var credit = BalanceUpdateEntry.fromRow(2,
                new BalanceUpdateSourceRow(2, "42", "CREDIT", "100", "USD", null, false));
        var debit = BalanceUpdateEntry.fromRow(3,
                new BalanceUpdateSourceRow(3, "42", "DEBIT", "100", "USD", null, false));

        assertNotEquals(credit.getFakeKey(), debit.getFakeKey());
    }

    @Test
    void duplicateFakeKeyMarksTheEntryInvalid() {
        var entry = BalanceUpdateEntry.fromRow(2,
                new BalanceUpdateSourceRow(2, "42", "CREDIT", "100", "USD", null, false));

        entry.validateForImport(true, snapshot());

        assertEquals(BalanceUpdateEntryStatus.INVALID, entry.getStatus());
        assertEquals("Duplicate fake_key in import", entry.getErrorMessage());
    }

    @Test
    void missingAccountFromTheBatchLookupIsInvalid() {
        var entry = BalanceUpdateEntry.fromRow(2,
                new BalanceUpdateSourceRow(2, "42", "CREDIT", "100", "USD", null, false));

        entry.validateForImport(false, null);

        assertEquals(BalanceUpdateEntryStatus.INVALID, entry.getStatus());
        assertEquals("Account not found", entry.getErrorMessage());
    }

    private static AccountBalanceSnapshot snapshot() {
        return new AccountBalanceSnapshot(42L, 1000L, 0L, "USD", 1L, Instant.now());
    }
}
