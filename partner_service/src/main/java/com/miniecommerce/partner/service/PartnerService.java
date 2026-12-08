package com.miniecommerce.partner.service;

import java.util.List;

import com.miniecommerce.partner.dto.AuthorizationRequest;
import com.miniecommerce.partner.dto.CaptureRequest;
import com.miniecommerce.partner.dto.PartnerAccepted;
import com.miniecommerce.partner.dto.PartnerCallback;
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
 * In-memory fake card network. Requests are accepted immediately and the final result is posted
 * back to the worker after a short delay, like an asynchronous acquirer callback.
 */
@Service
public class PartnerService {
  private static final Logger log = LoggerFactory.getLogger(PartnerService.class);

  private final Map<String, PendingCallback> callbacks = new ConcurrentHashMap<>();
  private final RestClient restClient;
  private final long callbackDelayMs;
  private final long retryDelayMs;

  public PartnerService(
      RestClient.Builder builder,
      @Value("${partner.callback-delay-ms:1000}") long callbackDelayMs,
      @Value("${partner.retry-delay-ms:2000}") long retryDelayMs) {
    SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
    requestFactory.setConnectTimeout(3000);
    requestFactory.setReadTimeout(3000);
    this.restClient = builder.requestFactory(requestFactory).build();
    this.callbackDelayMs = callbackDelayMs;
    this.retryDelayMs = retryDelayMs;
  }

  public PartnerAccepted authorize(AuthorizationRequest request) {
    return accept(
        "AUTHORIZATION",
        request.orderId(),
        request.callbackUrl(),
        request.decline() ? "DECLINED" : "AUTHORIZED", request.sagaStepFail());
  }

  public PartnerAccepted capture(CaptureRequest request) {
    return accept(
        "CAPTURE",
        request.orderId(),
        request.callbackUrl(),
        request.fail() ? "FAILED" : "CAPTURED", request.sagaStepFail());
  }

  private PartnerAccepted accept(
      String operation, String orderId, String callbackUrl, String result, List<String> sagaStepFail) {
    String key = operation + ":" + orderId;
    // Repeated worker calls for the same order are idempotent: keep the first outcome.
    PendingCallback callback =
        callbacks.computeIfAbsent(
            key,
            ignored ->
                new PendingCallback(
                    UUID.randomUUID().toString(),
                    orderId,
                    operation,
                    result,
                    callbackUrl,
                    System.currentTimeMillis() + callbackDelayMs, sagaStepFail));
    return new PartnerAccepted(callback.referenceId, operation + "_PENDING");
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
                  callback.referenceId, callback.sagaStepFail))
          .retrieve()
          .toBodilessEntity();
      callback.delivered = true;
      log.info(
          "Partner callback delivered orderId={} operation={} result={}",
          callback.orderId,
          callback.operation,
          callback.result);
    } catch (RuntimeException error) {
      callback.deliverAt = System.currentTimeMillis() + retryDelayMs;
      log.warn(
          "Partner callback failed orderId={} operation={}; retrying",
          callback.orderId,
          callback.operation,
          error);
    }
  }

  private static final class PendingCallback {
    private final String referenceId;
    private final List<String> sagaStepFail;
    private final String orderId;
    private final String operation;
    private final String result;
    private final String callbackUrl;
    private long deliverAt;
    private boolean delivered;

    private PendingCallback(
        String referenceId,
        String orderId,
        String operation,
        String result,
        String callbackUrl,
        long deliverAt, List<String> sagaStepFail) {
      this.referenceId = referenceId;
      this.sagaStepFail = List.copyOf(sagaStepFail);
      this.orderId = orderId;
      this.operation = operation;
      this.result = result;
      this.callbackUrl = callbackUrl;
      this.deliverAt = deliverAt;
    }
  }
}
