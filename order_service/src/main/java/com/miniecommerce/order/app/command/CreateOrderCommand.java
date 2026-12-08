package com.miniecommerce.order.app.command;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonAlias;

import com.miniecommerce.common.domain.SagaStepFail;
import java.util.List;

public record CreateOrderCommand(Long customerId, long shippingFee, List<Item> items,
    @JsonProperty("saga_step_fail") @JsonAlias("sagaStepFail") List<SagaStepFail> sagaStepFail) {
  public CreateOrderCommand { sagaStepFail = SagaStepFail.normalize(sagaStepFail); }
  public CreateOrderCommand(Long customerId, long shippingFee, List<Item> items) {
    this(customerId, shippingFee, items, List.of());
  }


    public record Item(String productId, int quantity, long unitPrice) {
    }
}