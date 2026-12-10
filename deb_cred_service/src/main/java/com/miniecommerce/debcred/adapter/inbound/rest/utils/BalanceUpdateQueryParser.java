package com.miniecommerce.debcred.adapter.inbound.rest.utils;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.common.query.AbstractQueryParser;
import com.miniecommerce.common.query.Filter;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Parses and validates balance-update import filters coming from the REST adapter. */
@Component
public class BalanceUpdateQueryParser extends AbstractQueryParser {

    private static final Set<String> ALLOWED_FIELDS = Set.of(
            "id", "status", "uploadFileName", "totalCount", "validCount", "warningCount",
            "invalidCount", "version", "error", "createdAt", "updatedAt");
    private static final Set<String> UPPERCASE_FIELDS = Set.of("status");

    public BalanceUpdateQueryParser(ObjectMapper objectMapper) {
        super(objectMapper);
    }

    @Override
    protected void validateFilter(Filter filter) {
        if (!ALLOWED_FIELDS.contains(filter.field())) {
            throw invalid("Unsupported filter field: " + filter.field());
        }
    }

    @Override
    protected Filter normalizeFilter(Filter filter) {
        if (!UPPERCASE_FIELDS.contains(filter.field()) || filter.value() == null) {
            return filter;
        }
        return new Filter(filter.field(), filter.operator(),
                filter.value().toUpperCase(Locale.ROOT), filter.values());
    }
}
