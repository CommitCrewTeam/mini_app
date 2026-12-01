package com.miniecommerce.order.adapter.inbound.rest;

import com.miniecommerce.common.response.ApiResponse;
import com.miniecommerce.order.adapter.inbound.rest.dto.OrderPreviewResponse;
import com.miniecommerce.order.adapter.inbound.rest.dto.OrderRequest;
import com.miniecommerce.order.adapter.inbound.rest.dto.OrderResponse;
import com.miniecommerce.order.adapter.inbound.rest.mapper.OrderRestMapper;
import com.miniecommerce.order.app.command.CreateOrderCommand;
import com.miniecommerce.order.app.port.inbound.CreateOrderUseCase;
import com.miniecommerce.order.app.port.inbound.PreviewOrderUseCase;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/orders")
public class OrderController {

    private final CreateOrderUseCase createOrderUseCase;
    private final PreviewOrderUseCase previewOrderUseCase;
    private final OrderRestMapper orderRestMapper;

    public OrderController(CreateOrderUseCase createOrderUseCase,
                           PreviewOrderUseCase previewOrderUseCase,
                           OrderRestMapper orderRestMapper) {
        this.createOrderUseCase = createOrderUseCase;
        this.previewOrderUseCase = previewOrderUseCase;
        this.orderRestMapper = orderRestMapper;
    }

    @PostMapping
    public reactor.core.publisher.Mono<ApiResponse<OrderResponse>> placeOrder(@jakarta.validation.Valid @RequestBody OrderRequest request) {
        CreateOrderCommand command = orderRestMapper.toCommand(request);
        return createOrderUseCase.placeOrder(command).map(orderRestMapper::toResponse).map(ApiResponse::success);
    }

    @PostMapping("/preview")
    public reactor.core.publisher.Mono<ApiResponse<OrderPreviewResponse>> previewOrder(@jakarta.validation.Valid @RequestBody OrderRequest request) {
        return previewOrderUseCase.preview(orderRestMapper.toPreviewCommand(request))
                .map(orderRestMapper::toPreviewResponse).map(ApiResponse::success);
    }
}