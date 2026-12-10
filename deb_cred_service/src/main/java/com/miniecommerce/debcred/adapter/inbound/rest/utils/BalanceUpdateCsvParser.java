package com.miniecommerce.debcred.adapter.inbound.rest.utils;

import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateSourceRow;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Parses {@code account_id,direction,amount,currency} CSV. This adapter only splits and trims; type
 * and business validation live in the domain entry factory. A header row is optional and detected by
 * the first column name.
 */
@Component
public class BalanceUpdateCsvParser {

    public List<BalanceUpdateSourceRow> parse(byte[] content) {
        if (content == null || content.length == 0) {
            throw new AppException(ErrorCode.BAD_REQUEST, "The uploaded file is empty");
        }
        String text = new String(content, StandardCharsets.UTF_8);
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        String[] lines = text.split("\\r?\\n", -1);
        List<BalanceUpdateSourceRow> rows = new ArrayList<>();
        boolean headerChecked = false;
        for (int index = 0; index < lines.length; index++) {
            String line = lines[index].trim();
            if (line.isEmpty()) {
                continue;
            }
            String[] cells = line.split(",", -1);
            if (!headerChecked) {
                headerChecked = true;
                if (cells[0].trim().equalsIgnoreCase("account_id")) {
                    continue;
                }
            }
            long rowNumber = index + 1L;
            if (cells.length != 4) {
                rows.add(new BalanceUpdateSourceRow(rowNumber, null, null, null, null,
                        "Expected 4 columns: account_id,direction,amount,currency"));
                continue;
            }
            rows.add(new BalanceUpdateSourceRow(rowNumber,
                    cells[0].trim(), cells[1].trim(), cells[2].trim(), cells[3].trim(), null));
        }
        return rows;
    }
}
