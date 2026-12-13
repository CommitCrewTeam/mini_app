package com.miniecommerce.order.app.service;

import com.miniecommerce.common.anotation.flow.FlowTransport;
import com.miniecommerce.common.anotation.flow.FlowNext;
import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.order.app.command.PreviewOrderCommand;
import com.miniecommerce.order.app.port.inbound.PreviewOrderUseCase;
import com.miniecommerce.order.adapter.outbound.client.InventoryClient;
import com.miniecommerce.order.adapter.outbound.client.PaymentMethodClient;
import com.miniecommerce.order.adapter.outbound.client.ShippingClient;
import com.miniecommerce.order.domain.InventoryItem;
import com.miniecommerce.order.domain.OrderPreview;
import com.miniecommerce.order.domain.PaymentOption;
import com.miniecommerce.order.domain.PreviewItem;
import com.miniecommerce.order.domain.ShippingOption;
import org.springframework.stereotype.Service;
import com.miniecommerce.order.adapter.outbound.client.dto.*;

import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.time.Duration;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

@Service
public class PreviewOrderApplicationService implements PreviewOrderUseCase {

    private final InventoryClient inventoryClient;
    private final ShippingClient shippingClient;
    private final PaymentMethodClient paymentClient;

    public PreviewOrderApplicationService(InventoryClient inventoryClient,
                                          ShippingClient shippingClient,
                                          PaymentMethodClient paymentClient) {
        this.inventoryClient = inventoryClient;
        this.shippingClient = shippingClient;
        this.paymentClient = paymentClient;
    }

    @Override
    @FlowStep(
            flow = "preview_order",
            id = "order.preview",
            next = {
                    @FlowNext(step = "inventory.preview_items", via = FlowTransport.HTTP, when = "Concurrent lookup"),
                    @FlowNext(step = "shipping.active_methods", via = FlowTransport.HTTP, when = "Concurrent lookup"),
                    @FlowNext(step = "payment_order.active_methods", via = FlowTransport.HTTP, when = "Concurrent lookup")
            })
    public Mono<OrderPreview> preview(PreviewOrderCommand command) {
        var ids = command.items().stream().map(PreviewOrderCommand.Item::productId).toList();
        return Mono.zip(loadInventory(ids),
                loadShippingOptions(), loadPaymentOptions()).map(result -> {
            var items = buildItems(command.items(), result.getT1());
            long subtotal = computeSubtotal(items);
            return new OrderPreview(command.customerId(), items, result.getT2(), result.getT3(), subtotal, subtotal);
        });
    }

    private Mono<List<InventoryItem>> loadInventory(List<String> ids) {
        if (ids.isEmpty()) return Mono.just(List.of());
        return Mono.fromCallable(() -> inventoryClient.getPhones(String.join(",", ids)))
                .subscribeOn(Schedulers.boundedElastic())
                .timeout(Duration.ofSeconds(5))
                .map(response -> {
                    Map<String, PhoneDto> phones = new HashMap<>();
                    if (response.getData() != null) {
                        response.getData().forEach(phone -> phones.put(phone.id().toString(), phone));
                    }
                    return ids.stream().map(id -> {
                        var phone = phones.get(id);
                        return new InventoryItem(id, phone == null ? null : phone.name(),
                                phone == null ? null : phone.detail(), phone != null && phone.active(),
                                phone == null ? 0 : phone.stock());
                    }).toList();
                });
    }

    private Mono<List<ShippingOption>> loadShippingOptions() {
        return Mono.fromCallable(shippingClient::findActive)
                .subscribeOn(Schedulers.boundedElastic())
                .timeout(Duration.ofSeconds(5))
                .map(response -> response.getData() == null ? List.of() : response.getData().stream()
                        .filter(ShippingMethodDto::active)
                        .map(dto -> new ShippingOption(dto.code(), dto.name(),
                                dto.baseFee() == null ? 0L : dto.baseFee().longValue()))
                        .toList());
    }

    private Mono<List<PaymentOption>> loadPaymentOptions() {
        return Mono.fromCallable(paymentClient::findActive)
                .subscribeOn(Schedulers.boundedElastic())
                .timeout(Duration.ofSeconds(5))
                .map(response -> response.getData() == null ? List.of() : response.getData().stream()
                        .filter(PaymentMethodDto::active)
                        .map(dto -> new PaymentOption(dto.code(), dto.name()))
                        .toList());
    }

    private List<PreviewItem> buildItems(List<PreviewOrderCommand.Item> requestedItems, List<InventoryItem> inventoryItems) {
        List<PreviewItem> items = new ArrayList<>(requestedItems.size());
        for (int i = 0; i < requestedItems.size(); i++) {
            PreviewOrderCommand.Item requested = requestedItems.get(i);
            InventoryItem inventory = inventoryItems.get(i);
            items.add(new PreviewItem(
                    requested.productId(),
                    requested.quantity(),
                    requested.unitPrice(),
                    inventory.name(),
                    inventory.detail(),
                    inventory.active(),
                    inventory.stock(),
                    inventory.isAvailable(requested.quantity())));
        }
        return items;
    }

    private long computeSubtotal(List<PreviewItem> items) {
        long subtotal = 0L;
        for (PreviewItem item : items) {
            subtotal += item.unitPrice() * item.quantity();
        }
        return subtotal;
    }
}