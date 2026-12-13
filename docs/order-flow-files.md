# Order Flow — File-Level Map (place_order)

> Mục đích: mô tả **luồng order flow theo file** (file nào gọi/xử lý file nào, dữ liệu đi qua đâu) để AI/dev khác đọc
> nhanh codebase.
>
> Phạm vi: `order_service` là trung tâm (`place_order`), có các điểm chạm HTTP/Kafka tới `inventory_service`,
`payment_order_service`, `shipping_service`.
>
> Lưu ý: đây là **flowchart theo file/step**, **không phải sequence diagram theo service lifeline**.

## 1) Luồng chính: tạo order -> reserve stock -> payment -> shipment

```mermaid
flowchart TD
    A["OrderController.java\nPOST /api/v1/orders\n(nhận Idempotency-Key)"] --> B["OrderRestMapper.java\ntoCommand(request, key)"]
    B --> C["PlaceOrderApplicationService.java\nplaceOrder()"]
    C --> C1{"có Idempotency-Key\n+ đã tồn tại?"}
    C1 -- "có, cùng payload" --> C2["trả order cũ (replay)"]
    C1 -- "có, khác payload" --> C3["409 CONFLICT"]
    C1 -- "không / chưa có" --> D["PlaceOrderApplicationService.java\ncreateOrder()\n- validate\n- OrderAggregateRoot.create()/addItem()"]
    D --> E["OrderPersistencePort / OrderPersistenceAdapter.java\nsave(order, idempotencyKey)"]
    D --> F["OrderOutboxAdapter.java\npublishOrderCreated(OrderPlaced)\n-> OrderOutboxMessage -> outbox table"]
    E --> G["(transactional) commit\norders + order_items + outbox"]
    F --> G
    G --> H["PlaceOrderApplicationService.java\ncontinuePlaceOrderAfterCreation()"]
    H --> I["InventoryClient.java (HTTP)\nreserveStock(ReserveStockCommand)\nkey = OrderFlowKeys.stockReservation(orderId)"]
    I --> J{"reservation status"}
    J -- "RESERVED" --> K["OrderPaymentTrackingService.java\ncreatePaymentAfterStockReservation()"]
    J -- "REJECTED" --> L["OrderPaymentTrackingService.java\ncancelOrderAfterStockRejection()\n-> CANCELLED"]
    J -- "lỗi/timeout" --> M["OrderPaymentTrackingService.java\nfailOpenOrder() -> CANCELLED + rethrow"]

    K --> K1["OrderPersistenceAdapter\nupdateStatusIfIn(PAYMENT_PROCESSING, from PENDING)"]
    K1 --> K2["PaymentCommandAdapter.java\npublish(PaymentCommand)\n-> outbox topic order.create_payment.command.payment_order"]
    K2 --> K3["(transactional) commit status + outbox"]

    K3 -. "Kafka (outbox relay)" .-> P["payment_order_service\n(nhận CreatePaymentOrderCommand)"]
    P -. "Kafka reply: payment_order.payment_result.reply.order" .-> Q["PaymentOrderResolvedListener.java\nhandle()"]
    Q --> Q1["validate + OrderInboxPort.insertIfAbsent(order.payment_result)"]
    Q1 --> Q2["(transactional)\nOrderPaymentTrackingService.applyPaymentResult()"]
    Q2 --> Q3{"paymentOrderSagaState"}
    Q3 -- "FAILED" --> Q4["updatePaymentResultIfIn -> CANCELLED"]
    Q3 -- "SUCCEEDED" --> Q5["updatePaymentResultIfIn -> PAYMENT_PROCESSED\n(chỉ khi update > 0)"]
    Q5 --> Q6["ShipmentCommandAdapter.java\npublish(ShipmentCommand)\n-> outbox topic order.create_shipment.command.shipping"]
    Q2 --> Q7["sau commit: settleStockReservation(orderId, paid)\nInventoryClient.commit/release (HTTP, idempotent)"]

    Q6 -. "Kafka (outbox relay)" .-> S["shipping_service\n(nhận CreateShipmentCommand)"]
    S -. "Kafka reply: shipping.shipment_result.reply.order" .-> T["ShipmentResolvedListener.java\nhandle()"]
    T --> T1["validate + OrderInboxPort.insertIfAbsent(order.shipment_result)"]
    T1 --> T2["(transactional)\nOrderShipmentTrackingService.applyShipmentResult()"]
    T2 --> T3{"shippingSagaState"}
    T3 -- "CREATED" --> T4["updateShipmentResultIfIn -> SHIPPED"]
    T3 -- "FAILED" --> T5["updateShipmentResultIfIn -> giữ PAYMENT_PROCESSED + ghi lỗi"]
```

## 2) Nhánh phụ: chạy tiếp order đã tạo sẵn (batch/manual)

```mermaid
flowchart LR
    X["OrderController.java\nPOST /api/v1/orders/executeSingleAfterCreation?orderId=..."]
      --> Y["PlaceOrderApplicationService.java\nexecute(orderId)\nfindById()"]
      --> Z["continuePlaceOrderAfterCreation()\n(tái dùng đúng nhánh reserve stock ở mục 1)"]
```

## 3) File nào chịu trách nhiệm gì (theo flow)

| File                                                                                                    | Vai trò trong flow                                                                                                                 |
|---------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------------------------------------------------|
| `order_service/.../adapter/inbound/rest/OrderController.java`                                           | Entrypoint HTTP (`placeOrder`, `previewOrder`, `search`, `executeSingleAfterCreation`, `getOrder`).                                |
| `order_service/.../adapter/inbound/rest/mapper/OrderRestMapper.java`                                    | Map request -> command/response.                                                                                                   |
| `order_service/.../app/service/PlaceOrderApplicationService.java`                                       | Orchestrate tạo order: validate, idempotency key, lưu order + outbox `OrderPlaced`, gọi reserve stock, quyết định nhánh tiếp theo. |
| `order_service/.../app/service/OrderPaymentTrackingService.java`                                        | Tạo payment command sau reserve; xử lý payment result; settle stock với inventory; fail-open/cancel.                               |
| `order_service/.../app/service/OrderShipmentTrackingService.java`                                       | Áp shipment result vào trạng thái order.                                                                                           |
| `order_service/.../adapter/outbound/client/InventoryClient.java`                                        | HTTP call sang inventory (reserve/commit/release stock).                                                                           |
| `order_service/.../adapter/outbound/client/PaymentOrderClient.java`                                     | HTTP call tra cứu payment order (dùng bởi `findPaymentByOrderId`).                                                                 |
| `order_service/.../adapter/outbound/messaging/OrderOutboxAdapter.java`                                  | Ghi outbox event `OrderPlaced`.                                                                                                    |
| `order_service/.../adapter/outbound/messaging/PaymentCommandAdapter.java`                               | Ghi outbox command `CreatePaymentOrderCommand` (topic `order.create_payment.command.payment_order`).                               |
| `order_service/.../adapter/outbound/messaging/ShipmentCommandAdapter.java`                              | Ghi outbox command `CreateShipmentCommand` (topic `order.create_shipment.command.shipping`).                                       |
| `order_service/.../adapter/inbound/messaging/PaymentOrderResolvedListener.java`                         | Consume payment reply (`payment_order.payment_result.reply.order`), dedup inbox, apply result trong tx, rồi settle stock.          |
| `order_service/.../adapter/inbound/messaging/ShipmentResolvedListener.java`                             | Consume shipment reply (`shipping.shipment_result.reply.order`), dedup inbox, apply result trong tx.                               |
| `order_service/.../app/port/outbound/persistence/*` + `.../adapter/outbound/persistence/r2dbc/*`        | Lưu order/inbox/outbox và update trạng thái có điều kiện (`update*IfIn` / `updatePaymentResultIfIn` / `updateShipmentResultIfIn`). |
| `order_service/.../domain/*` (`OrderAggregateRoot`, `OrderFlowKeys`, `OrderStatus`, event/command POJO) | Rule dữ liệu/trạng thái và key idempotent cho flow.                                                                                |

## 4) Điểm chạm ngoài order_service (để trace end-to-end)

- Reserve stock: `InventoryClient` (HTTP) -> `inventory_service`.
- Payment command: `PaymentCommandAdapter` (outbox/Kafka) -> `payment_order_service` xử lý -> reply
  `PaymentOrderResolved` về `PaymentOrderResolvedListener`.
- Shipment command: `ShipmentCommandAdapter` (outbox/Kafka, chỉ khi payment `SUCCEEDED`) -> `shipping_service` xử lý ->
  reply `ShipmentResolved` về `ShipmentResolvedListener`.

## 5) Ghi chú bất biến / hành vi quan trọng (đúng theo code hiện tại)

- **Idempotency tạo order**: cùng `Idempotency-Key` + cùng payload => trả lại order cũ; khác payload => `409 CONFLICT`.
- **Ranh giới transaction**: `placeOrder()` lưu `orders + order_items + outbox(OrderPlaced)` trong transaction; **sau
  commit** mới gọi inventory reserve (không giữ DB tx lúc gọi HTTP).
- **Guard chống duplicate payment command**: `createPaymentAfterStockReservation()` chỉ publish command khi chuyển
  `PENDING -> PAYMENT_PROCESSING` thành công (`updateStatusIfIn`).
- **Payment result**: listener validate + dedup inbox (`order.payment_result`, key theo `orderId`), apply result trong
  transaction; `settleStockReservation()` chạy sau commit và là idempotent (retry an toàn). Shipment command chỉ ghi khi
  payment `SUCCEEDED` và update trạng thái thực sự xảy ra (`> 0`).
- **Shipment result**: dedup inbox (`order.shipment_result`, key theo `orderId`), rồi áp trạng thái trong transaction (
  `CREATED -> SHIPPED`, `FAILED -> giữ PAYMENT_PROCESSED + ghi lỗi`).
- **Lỗi giữa chừng**: reserve/payment-command lỗi có thể đi qua `failOpenOrder()` để đóng order đang mở (`PENDING`/
  `PAYMENT_PROCESSING`) thành `CANCELLED` (kèm error).
