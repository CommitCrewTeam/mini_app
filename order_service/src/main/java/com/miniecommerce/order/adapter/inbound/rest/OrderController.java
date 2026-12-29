package com.miniecommerce.order.adapter.inbound.rest;

import com.miniecommerce.common.response.ApiResponse;
import com.miniecommerce.order.adapter.inbound.rest.dto.OrderFilterRequest;
import com.miniecommerce.order.adapter.inbound.rest.dto.OrderPreviewResponse;
import com.miniecommerce.order.adapter.inbound.rest.dto.OrderRequest;
import com.miniecommerce.order.adapter.inbound.rest.dto.OrderResponse;
import com.miniecommerce.order.adapter.inbound.rest.mapper.OrderRestMapper;
import com.miniecommerce.order.adapter.inbound.rest.utils.OrderQueryParser;
import com.miniecommerce.order.app.command.CreateOrderCommand;
import com.miniecommerce.order.app.command.ListOrdersCommand;
import com.miniecommerce.order.app.port.inbound.CreateOrderUseCase;
import com.miniecommerce.order.app.port.inbound.ExecuteOrderAfterCreationUseCase;
import com.miniecommerce.order.app.port.inbound.ListOrdersUseCase;
import com.miniecommerce.order.app.port.inbound.PreviewOrderUseCase;
import com.miniecommerce.order.domain.OrderPojo.OrderPage;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/orders")
public class OrderController {

    private final CreateOrderUseCase createOrderUseCase;
    private final PreviewOrderUseCase previewOrderUseCase;
    private final ListOrdersUseCase listOrdersUseCase;
    private final ExecuteOrderAfterCreationUseCase executeOrderAfterCreationUseCase;
    private final OrderQueryParser orderQueryParser;
    private final OrderRestMapper orderRestMapper;

    public OrderController(CreateOrderUseCase createOrderUseCase,
                           PreviewOrderUseCase previewOrderUseCase,
                           ListOrdersUseCase listOrdersUseCase,
                           ExecuteOrderAfterCreationUseCase executeOrderAfterCreationUseCase,
                           OrderQueryParser orderQueryParser,
                           OrderRestMapper orderRestMapper) {
        this.createOrderUseCase = createOrderUseCase;
        this.previewOrderUseCase = previewOrderUseCase;
        this.listOrdersUseCase = listOrdersUseCase;
        this.executeOrderAfterCreationUseCase = executeOrderAfterCreationUseCase;
        this.orderQueryParser = orderQueryParser;
        this.orderRestMapper = orderRestMapper;
    }

    /**
     * Optional {@code Idempotency-Key} header: one order per key. A replay returns the order the
     * first request created and resumes its PENDING work; a different payload is a 409.
     */
    @PostMapping
    public reactor.core.publisher.Mono<ApiResponse<OrderResponse>> placeOrder(
            @jakarta.validation.Valid @RequestBody OrderRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        CreateOrderCommand command = orderRestMapper.toCommand(request, idempotencyKey);
        return createOrderUseCase.placeOrder(command).map(orderRestMapper::toResponse).map(ApiResponse::success);
    }

    @PostMapping("/preview")
    public reactor.core.publisher.Mono<ApiResponse<OrderPreviewResponse>> previewOrder(@jakarta.validation.Valid @RequestBody OrderRequest request) {
        return previewOrderUseCase.preview(orderRestMapper.toPreviewCommand(request))
                .map(orderRestMapper::toPreviewResponse).map(ApiResponse::success);
    }

    /**
     * Paginated, filtered order list for the order screen. Same filter protocol as the
     * inventory import list: a JSON array of {field, operator, value/values}.
     */
    @PostMapping("/search")
    public reactor.core.publisher.Mono<ApiResponse<OrderPage>> search(
            @RequestBody OrderFilterRequest request,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        ListOrdersCommand command =
                new ListOrdersCommand(orderQueryParser.parse(request.filters()), page, size);
        return listOrdersUseCase.list(command)
                .map(result -> ApiResponse.success(result, "Orders retrieved"));
    }

    /**
     * Runs the post-creation place_order step (stock reservation + payment command) for a single
     * order that is still PENDING, e.g. one created by a batch import. Returns the updated order.
     */
    @PostMapping("/executeSingleAfterCreation")
    public reactor.core.publisher.Mono<ApiResponse<OrderResponse>> executeSingleAfterCreation(
            @RequestParam Long orderId) {
        return executeOrderAfterCreationUseCase.execute(orderId)
                .map(orderRestMapper::toResponse)
                .map(ApiResponse::success);
    }

    @GetMapping("/{id}")
    public reactor.core.publisher.Mono<ApiResponse<OrderResponse>> getOrder(@PathVariable Long id) {
        return listOrdersUseCase.getOrder(id)
                .map(orderRestMapper::toResponse)
                .map(ApiResponse::success);
    }
}
