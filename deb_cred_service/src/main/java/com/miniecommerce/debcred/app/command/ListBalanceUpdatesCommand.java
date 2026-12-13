package com.miniecommerce.debcred.app.command;

import com.miniecommerce.common.query.Filter;

import java.util.List;

public record ListBalanceUpdatesCommand(List<Filter> filters,
        int page,
        int size) {
}
