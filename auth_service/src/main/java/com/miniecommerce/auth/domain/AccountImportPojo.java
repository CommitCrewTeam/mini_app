package com.miniecommerce.auth.domain;

import java.util.UUID;

/** Shared data carriers for the account import workflow. */
public final class AccountImportPojo {

  /** One row read from the account Excel file. */
  public record AccountImportRow(
      int rowNumber, String username, String password, long balance, boolean active) {}

  /** Account row ready to be written to auth_accounts. */
  public record AccountImportRecord(
      UUID id, String username, String passwordHash, long balance, boolean active) {}

  private AccountImportPojo() {}
}
