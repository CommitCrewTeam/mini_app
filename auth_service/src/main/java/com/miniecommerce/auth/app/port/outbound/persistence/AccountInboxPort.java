package com.miniecommerce.auth.app.port.outbound.persistence;

import java.util.List;
import java.util.Optional;

public interface AccountInboxPort {
    int insertIfAbsent(String messageId, String operationKey, String fingerprint);

    List<String> findFingerprints(String messageId, String operationKey);

    Optional<String> findResponse(String operationKey);

    int updateResponse(String operationKey, String response);
}
