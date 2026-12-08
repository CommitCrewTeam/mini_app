package com.miniecommerce.paymentworker.adapter.outbound.rest.dto;

/** Request bodies accepted by the simulated partner service. */
public final class PartnerRequestDtos {
  private PartnerRequestDtos() {}

  public record Authorization(
      String orderId, long amount, String currency, String callbackUrl, boolean decline) {}

  public record Capture(
      String orderId, long amount, String currency, String callbackUrl, boolean fail) {}
}
