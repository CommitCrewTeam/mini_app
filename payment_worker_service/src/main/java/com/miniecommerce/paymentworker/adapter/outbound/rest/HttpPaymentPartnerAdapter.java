package com.miniecommerce.paymentworker.adapter.outbound.rest;

import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.paymentworker.adapter.outbound.rest.dto.PartnerRequestDtos.Authorization;
import com.miniecommerce.paymentworker.adapter.outbound.rest.dto.PartnerRequestDtos.Capture;
import com.miniecommerce.paymentworker.app.port.outbound.client.PaymentPartnerPort;
import com.miniecommerce.paymentworker.domain.PaymentAttemptRecord;
import com.miniecommerce.paymentworker.domain.PaymentWorkerPojo.PaymentCommand;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

/** Submits asynchronous operations to the fake partner and waits for its callback. */
@Component
public class HttpPaymentPartnerAdapter implements PaymentPartnerPort {
  private final WebClient client;
  private final String callbackBaseUrl;
  private final boolean simulateDecline;
  private final boolean simulateCaptureFailure;

  public HttpPaymentPartnerAdapter(
      WebClient.Builder builder,
      @Value("${app.partner.url:http://localhost:6016}") String url,
      @Value("${app.partner.callback-base-url:http://localhost:6015}") String callbackBaseUrl,
      @Value("${app.partner.simulate-decline:false}") boolean simulateDecline,
      @Value("${app.partner.simulate-capture-failure:false}") boolean simulateCaptureFailure) {
    this.client = builder.baseUrl(url).build();
    this.callbackBaseUrl = callbackBaseUrl;
    this.simulateDecline = simulateDecline;
    this.simulateCaptureFailure = simulateCaptureFailure;
  }

  @Override
  @FlowStep(flow = "place_order", id = "payment_worker.partner_authorize")
  public Mono<Void> requestAuthorization(PaymentAttemptRecord attempt) {
    PaymentCommand command = attempt.command();
    return submit(
        "/api/v1/partner/authorizations",
        new Authorization(
            command.orderId(),
            command.amount(),
            command.currency(),
            callbackUrl(command.orderId()),
            simulateDecline));
  }

  @Override
  @FlowStep(flow = "place_order", id = "payment_worker.partner_capture")
  public Mono<Void> requestCapture(PaymentAttemptRecord attempt) {
    PaymentCommand command = attempt.command();
    return submit(
        "/api/v1/partner/captures",
        new Capture(
            command.orderId(),
            command.amount(),
            command.currency(),
            callbackUrl(command.orderId()),
            simulateCaptureFailure));
  }

  private Mono<Void> submit(String uri, Object body) {
    return client
        .post()
        .uri(uri)
        .bodyValue(body)
        .retrieve()
        .toBodilessEntity()
        .timeout(Duration.ofSeconds(5))
        .then();
  }

  private String callbackUrl(String orderId) {
    return callbackBaseUrl + "/internal/v1/payment-attempts/" + orderId + "/partner-callback";
  }
}
