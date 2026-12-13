package com.miniecommerce.partner.service;

import com.miniecommerce.partner.dto.PartnerCallback;
import com.miniecommerce.partner.dto.PartnerRequest;
import com.miniecommerce.partner.dto.PartnerResult;
import com.miniecommerce.partner.strategy.PartnerContext;
import com.miniecommerce.partner.strategy.PartnerStrategy;
import com.miniecommerce.partner.strategy.PartnerStrategyFactory;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

/**
 * Simulated external partner gateway.
 *
 * <p>Mọi request đi vào đúng một method {@link #process(PartnerRequest)}: chọn strategy theo
 * {@code partner} code, đưa vào {@link PartnerContext} rồi gọi {@code process}. Payment vẫn trả
 * kết quả ngay và callback sau 1 giây để payment worker chạy đúng flow cũ.
 */
@Service
public class PartnerService {
    private static final Logger log = LoggerFactory.getLogger(PartnerService.class);

    private final Map<String, PendingCallback> callbacks = new ConcurrentHashMap<>();
    private final RestClient restClient;
    private final PartnerStrategyFactory strategyFactory;
    private final long callbackDelayMs;
    private final long retryDelayMs;

    public PartnerService(
            RestClient.Builder builder,
            PartnerStrategyFactory strategyFactory,
            @Value("${partner.callback-delay-ms:1000}") long callbackDelayMs,
            @Value("${partner.retry-delay-ms:2000}") long retryDelayMs) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(3000);
        requestFactory.setReadTimeout(3000);
        this.restClient = builder.requestFactory(requestFactory).build();
        this.strategyFactory = strategyFactory;
        this.callbackDelayMs = callbackDelayMs;
        this.retryDelayMs = retryDelayMs;
    }

    /**
     * The single entry point: resolve the strategy, run it, then schedule a callback if needed.
     */
    public PartnerResult process(PartnerRequest request) {
        PartnerStrategy strategy = strategyFactory.resolve(request);
        PartnerResult result = new PartnerContext(strategy).process(request);
        if (!request.action().async() || request.callbackUrl() == null) {
            return result;
        }
        return accept(strategy.code(), request, result);
    }

    private PartnerResult accept(String partnerCode, PartnerRequest request, PartnerResult result) {
        String operation = request.action().operation();
        // Repeated worker calls for the same order and partner are idempotent: keep the first outcome.
        String key = operation + ":" + partnerCode + ":" + request.orderId();
        PendingCallback callback =
                callbacks.computeIfAbsent(
                        key,
                        ignored ->
                                new PendingCallback(
                                        partnerCode + "-" + UUID.randomUUID(),
                                        partnerCode,
                                        request.orderId(),
                                        operation,
                                        result.status(),
                                        request.callbackUrl(),
                                        System.currentTimeMillis() + callbackDelayMs,
                                        request.sagaStepFail()));
        return new PartnerResult(
                partnerCode,
                request.action(),
                operation + "_PENDING",
                callback.referenceId,
                null,
                0,
                0,
                result.message());
    }

    @Scheduled(fixedDelayString = "${partner.delivery-interval-ms:250}")
    public void deliverDueCallbacks() {
        long now = System.currentTimeMillis();
        callbacks.values().stream()
                .filter(callback -> !callback.delivered && callback.deliverAt <= now)
                .forEach(this::deliver);
    }

    private void deliver(PendingCallback callback) {
        try {
            restClient
                    .post()
                    .uri(callback.callbackUrl)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(
                            new PartnerCallback(
                                    callback.orderId,
                                    callback.operation,
                                    callback.result,
                                    callback.referenceId,
                                    callback.partnerCode,
                                    callback.sagaStepFail))
                    .retrieve()
                    .toBodilessEntity();
            callback.delivered = true;
            log.info(
                    "Partner callback delivered orderId={} partner={} operation={} result={}",
                    callback.orderId,
                    callback.partnerCode,
                    callback.operation,
                    callback.result);
        } catch (RuntimeException error) {
            callback.deliverAt = System.currentTimeMillis() + retryDelayMs;
            log.warn(
                    "Partner callback failed orderId={} partner={} operation={}; retrying",
                    callback.orderId,
                    callback.partnerCode,
                    callback.operation,
                    error);
        }
    }

    private static final class PendingCallback {
        private final String referenceId;
        private final String partnerCode;
        private final List<String> sagaStepFail;
        private final String orderId;
        private final String operation;
        private final String result;
        private final String callbackUrl;
        private long deliverAt;
        private boolean delivered;

        private PendingCallback(
                String referenceId,
                String partnerCode,
                String orderId,
                String operation,
                String result,
                String callbackUrl,
                long deliverAt,
                List<String> sagaStepFail) {
            this.referenceId = referenceId;
            this.partnerCode = partnerCode;
            this.sagaStepFail = List.copyOf(sagaStepFail);
            this.orderId = orderId;
            this.operation = operation;
            this.result = result;
            this.callbackUrl = callbackUrl;
            this.deliverAt = deliverAt;
        }
    }
}
