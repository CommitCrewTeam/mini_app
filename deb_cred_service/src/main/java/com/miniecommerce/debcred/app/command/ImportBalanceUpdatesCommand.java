package com.miniecommerce.debcred.app.command;

import java.nio.file.Path;

/**
 * Staged by the web adapter; service and job own cleanup from here on.
 */
public record ImportBalanceUpdatesCommand(String originalFilename,
        Path inputFile) {
}
