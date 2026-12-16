package com.miniecommerce.auth.app.port.outbound.persistence;

import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountInboxClaim;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountInboxEntry;

public interface AccountInboxPort {
    AccountInboxClaim claim(AccountInboxEntry entry);

    int updateResponse(String operationKey, String response);
}
