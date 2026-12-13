package com.miniecommerce.partner.strategy;

import com.miniecommerce.partner.domain.PartnerAction;
import com.miniecommerce.partner.domain.PartnerType;
import com.miniecommerce.partner.dto.PartnerRequest;
import com.miniecommerce.partner.exception.UnknownPartnerException;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Chọn strategy theo code tại runtime; payment và shipping dùng chung một registry.
 */
@Component
public class PartnerStrategyFactory {
    private final Map<String, PartnerStrategy> strategies;
    private final String defaultPaymentCode;
    private final String defaultShipperCode;

    public PartnerStrategyFactory(
            List<PartnerStrategy> strategies,
            @Value("${partner.default-payment:VNPAY}") String defaultPaymentCode,
            @Value("${partner.default-shipper:GHN}") String defaultShipperCode) {
        this.strategies = index(strategies);
        this.defaultPaymentCode = normalize(defaultPaymentCode);
        this.defaultShipperCode = normalize(defaultShipperCode);
    }

    public PartnerStrategy resolve(PartnerRequest request) {
        PartnerAction action = request.action();
        String code = normalize(request.partner());
        if (code.isEmpty()) {
            code = action.type() == PartnerType.PAYMENT ? defaultPaymentCode : defaultShipperCode;
        }
        PartnerStrategy strategy = strategies.get(code);
        if (strategy == null) {
            throw new UnknownPartnerException(action.type().name(), request.partner(), strategies.keySet());
        }
        return strategy;
    }

    private static Map<String, PartnerStrategy> index(List<PartnerStrategy> strategies) {
        Map<String, PartnerStrategy> indexed = new TreeMap<>();
        for (PartnerStrategy strategy : strategies) {
            PartnerStrategy previous = indexed.put(normalize(strategy.code()), strategy);
            if (previous != null) {
                throw new IllegalStateException("Duplicate partner code: " + strategy.code());
            }
        }
        return Collections.unmodifiableMap(indexed);
    }

    private static String normalize(String code) {
        return code == null ? "" : code.trim().toUpperCase(Locale.ROOT);
    }
}
