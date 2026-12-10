package com.miniecommerce.debcred.app.command;

import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateSourceRow;
import java.util.List;

/** Parsed CSV rows plus the original filename; the web adapter parses, the service validates. */
public record ImportBalanceUpdatesCommand(String originalFilename, List<BalanceUpdateSourceRow> rows) {
}
