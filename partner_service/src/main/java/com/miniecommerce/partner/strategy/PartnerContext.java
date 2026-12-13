package com.miniecommerce.partner.strategy;

import com.miniecommerce.partner.dto.PartnerRequest;
import com.miniecommerce.partner.dto.PartnerResult;

/**
 * Context của Strategy Pattern: giữ một strategy và delegate sang nó.
 *
 * <p>{@link #set(PartnerStrategy)} cho phép đổi strategy runtime; {@link #process(PartnerRequest)}
 * chỉ là một dòng delegation, không có if/switch theo provider.
 */
public class PartnerContext {
    private PartnerStrategy strategy;

    public PartnerContext(PartnerStrategy strategy) {
        this.strategy = strategy;
    }

    public void set(PartnerStrategy strategy) {
        this.strategy = strategy;
    }

    public PartnerResult process(PartnerRequest request) {
        return strategy.process(request);
    }
}
