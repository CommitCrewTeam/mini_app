package com.miniecommerce.debcred.app.command;

public record ApproveBalanceUpdateCommand(Long importId,
        boolean warningSkip) {
}
