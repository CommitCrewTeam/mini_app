package com.miniecommerce.auth.domain;


/**
 * Shared data carriers for the account import workflow.
 */
public final class AccountImportPojo {

    /**
     * One row read from the account Excel file.
     */
    public record AccountImportRow(
            int rowNumber,
            String username,
            String password,
            long balance,
            boolean active) {
    }

    /**
     * Account row ready to be written to auth_accounts.
     */
    public record AccountImportRecord(
            String username,
            String passwordHash,
            long balance,
            boolean active) {
    }

    private AccountImportPojo() {
    }
}
