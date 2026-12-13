# Flow đặt hàng và hướng dẫn debug

> ⚠️ **Đã lỗi thời một phần.** Xem [place-order-full-flow.md](place-order-full-flow.md) (snapshot 2026-12-07) để có flow
> hiện tại và file map.

Tài liệu đối chiếu source và config ngày 2026-12-02; chưa chạy thử giao dịch thực tế. Các port bên dưới là giá trị mặc
định, có thể được ghi đè bằng biến môi trường.

**Đặt hàng trả về `PENDING` trước; tồn kho và thanh toán chạy tiếp qua Kafka và các job polling.** Debug mỗi
`OrderController` chỉ thấy đoạn tạo đơn.

## 1. Flow từ order_service

```mermaid
flowchart TD
    FE["Client"] -->|"POST /order_service/api/v1/orders"| GW["api_gateway :6002"]
    GW -->|"POST /api/v1/orders"| O["order_service :6005<br/>OrderController → placeOrder"]
    O --> DB["Cùng transaction DB:<br/>lưu đơn PENDING + order_outbox"]
    DB --> R["Trả đơn PENDING cho client"]
    DB --> PUB["OrderOutboxPublishingJob<br/>job đọc outbox"]

    PUB -. "Kafka: order.placed" .-> N["notification_service<br/>hiện chỉ log event"]
    PUB -. "Kafka: inventory.reserve_stock.command" .-> I["inventory_service :6004<br/>kiểm tra và trừ tồn kho"]

    I -->|"Không đủ hàng"| REJ["stock_reservation = REJECTED<br/>hiện chưa gửi reply thất bại"]
    I -. "Kafka: inventory.reserve_stock.reply / RESERVED" .-> OP["order_service<br/>tạo order_payment = PENDING"]

    OP -->|"job submit / poll HTTP"| P["payment_order_service :6006"]
    P -->|"1. Tạo transaction / poll HELD"| T["transaction_service :6014"]
    T -->|"2. HTTP HOLD trực tiếp"| A["auth_service :6003<br/>held_amount += amount"]
    A -->|"Kết quả HOLD đã commit"| T

    P -->|"3. Chỉ khi transaction HELD: submit / poll"| E["payment_worker_service :6015"]
    E -->|"Skip external call"| PARTNER["SkippedPaymentPartnerAdapter<br/>local bypass, SUCCEEDED"]

    P -->|"4. Kết quả partner: POST / RELEASE"| T
    T -->|"5. HTTP POST / RELEASE đồng bộ"| A
    A --> DBPAY["Cùng DB transaction:<br/>SELECT FOR UPDATE<br/>cập nhật account_balance<br/>POST ghi DEBIT + CREDIT"]
    DBPAY -->|"Commit xong mới trả kết quả"| T

```

Các lời gọi nội bộ HTTP dùng URL trực tiếp theo config mặc định. HOLD/POST/RELEASE gọi thẳng auth đồng bộ. Payment-order
poll kết quả worker; kết quả chốt tiền được poll theo transaction → payment-order → order. Auth ghi số dư và journal
trong cùng DB transaction, không dùng Kafka cho luồng tiền.

Nếu gọi **`POST /api/v1/orders/preview`**, đó là nhánh riêng: `PreviewOrderApplicationService.preview()` gọi song song:

- `inventory_service`: lấy thông tin và tồn kho.
- `shipping_service :6007`: lấy phương thức vận chuyển.
- `payment_order_service :6006`: lấy phương thức thanh toán.

Flow tạo đơn hiện chưa gọi shipping để tạo vận đơn, cũng không gọi `product_service`.

## 2. Breakpoint theo thứ tự xử lý

Các link trỏ tới source tương đối từ thư mục `docs/flow/order_flow1`; tên method là vị trí đặt breakpoint.

| Bước                          | Breakpoint                                                                                                                                                                                                                                                                                         | Cần xem                                                                      |
|-------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------|
| 1. Nhận request               | [OrderController.placeOrder](../../../order_service/src/main/java/com/miniecommerce/order/adapter/inbound/rest/OrderController.java)                                                                                                                                                               | `accountId`, `items`, `shippingFee`                                          |
| 2. Tạo đơn                    | [PlaceOrderApplicationService.placeOrder](../../../order_service/src/main/java/com/miniecommerce/order/app/service/PlaceOrderApplicationService.java)                                                                                                                                              | `order.id`, tổng tiền, kết quả save                                          |
| 3. Ghi event                  | [OrderOutboxAdapter.publishOrderCreated](../../../order_service/src/main/java/com/miniecommerce/order/adapter/outbound/messaging/OrderOutboxAdapter.java)                                                                                                                                          | Hai message `order.placed`, `inventory.reserve_stock.command`                |
| 4. Gửi Kafka                  | [OrderOutboxPublishingJob.publishNextOutboxMessage](../../../order_service/src/main/java/com/miniecommerce/order/adapter/outbound/messaging/OrderOutboxPublishingJob.java)                                                                                                                         | Trong lambda `message`: topic, payload; DB `published_at`, `last_error`      |
| 5. Nhận lệnh tồn kho          | [ReserveStockCommandListener.handleReserveStockCommand](../../../inventory_service/src/main/java/com/miniecommerce/inventory/adapter/inbound/messaging/ReserveStockCommandListener.java)                                                                                                           | `command.orderId`, Redis cache có khiến return sớm không                     |
| 6. Trừ tồn                    | [ReserveStockService.reserveNew](../../../inventory_service/src/main/java/com/miniecommerce/inventory/app/service/ReserveStockService.java)                                                                                                                                                        | `active`, `stock`, `available`; `RESERVED` hay `REJECTED`                    |
| 7. Order nhận kết quả         | [StockReservedEventListener.handleStockReservedEvent](../../../order_service/src/main/java/com/miniecommerce/order/adapter/inbound/messaging/StockReservedEventListener.java)                                                                                                                      | `reply.status`; có tạo dòng `order_payment` không                            |
| 8. Bắt đầu thanh toán         | [OrderPaymentTrackingService.submitOrPollPayment](../../../order_service/src/main/java/com/miniecommerce/order/app/service/OrderPaymentTrackingService.java)                                                                                                                                       | `PENDING` thì submit payment-order, các trạng thái tiếp theo thì poll        |
| 9. Điều phối tiền             | [TransactionProcessingService.processNextTransactionStep](../../../transaction_service/src/main/java/com/miniecommerce/transaction/app/service/TransactionProcessingService.java)                                                                                                                  | `row.status()`: `HOLD_PENDING` → `HELD` → `POST_PENDING` / `RELEASE_PENDING` |
| 10. Giữ tiền / cập nhật số dư | [AccountBalanceService.executeBalanceCommand](../../../auth_service/src/main/java/com/miniecommerce/auth/app/service/AccountBalanceService.java), [AccountJournalService.recordTransferEntries](../../../auth_service/src/main/java/com/miniecommerce/auth/app/service/AccountJournalService.java) | Khóa hold và balance, `action`, cặp DEBIT/CREDIT, kết quả commit             |
| 11. Gửi payment               | [PaymentOrderWorkflowService.processNextPaymentStep](../../../payment_order_service/src/main/java/com/miniecommerce/paymentorder/app/service/PaymentOrderWorkflowService.java)                                                                                                                     | Kết quả submit / poll worker                                                 |
| 12. Gọi partner               | [PaymentWorkerService.processNextPaymentStep](../../../payment_worker_service/src/main/java/com/miniecommerce/paymentworker/app/service/PaymentWorkerService.java)                                                                                                                                 | `PENDING`, `SENT`, `UNKNOWN`, kết quả partner                                |

## 3. Những chỗ dễ tưởng là debug bị mất flow

- **Đơn vẫn `PENDING` dù thanh toán xong:** code hiện chỉ cập nhật `order_payment`; chưa nối kết quả thanh toán vào
  `order.confirm()` / `order.cancel()`.
- **Hết hàng thì flow dừng:** inventory lưu `REJECTED` nhưng listener chỉ gửi reply khi `RESERVED`, nên order chưa nhận
  được nhánh thất bại.
- **Breakpoint ở `PlaceOrderDomainService.crossDomainValidate()` không bắt:** service này được inject nhưng
  `placeOrder()` hiện không gọi nó.
- **Kẹt `HOLD_PENDING` hoặc POST/RELEASE:** kiểm tra `AUTH_URL`, `TRANSACTION_SETTLEMENT_ACCOUNT`, log auth và bảng
  `account_inbox` / `ledger_hold`. Các API tiền nội bộ không yêu cầu token. Auth trả kết quả sau khi commit; lỗi DB
  rollback toàn bộ và worker retry.
- **Kẹt `UNKNOWN`:** worker chuyển lỗi/timeout partner thành `UNKNOWN` rồi poll tiếp. Adapter hiện tại là
  `SkippedPaymentPartnerAdapter`: trả `SUCCEEDED` ngay, tạm bỏ qua gọi HTTP sang partner thật.

## 4. Cách lần một đơn khi debug

1. Lấy `orderId` từ bước tạo đơn làm dấu xuyên suốt các service, message và bản ghi DB.
2. Chạy Debug các service ở đoạn cần bắt; đặt breakpoint bên trong lambda `flatMap` / `map` để quan sát lúc xử lý dữ
   liệu.
3. Không thể F7 xuyên sang service khác hoặc qua Kafka; phải Resume để breakpoint bên nhận bắt tiếp.
4. Các HTTP client trong flow có timeout 5 giây nên dừng lâu ở service nhận có thể khiến bên gọi timeout/retry.

Request cần `accountId` là UUID tài khoản auth; `productId` là chuỗi số dương tương ứng `inventory.phone.id`.

## 5. Tên class, hàm và topic để lần flow

| Vai trò                                 | Class                          | Hàm bắt đầu                             |
|-----------------------------------------|--------------------------------|-----------------------------------------|
| Order gửi payment và theo dõi kết quả   | `OrderPaymentTrackingService`  | `submitOrPollUnfinishedOrderPayments()` |
| Job payment-order                       | `PaymentOrderPollingJob`       | `processPendingPaymentOrders()`         |
| Điều phối giữ tiền, worker và chốt tiền | `PaymentOrderWorkflowService`  | `processNextPaymentStep()`              |
| Job transaction                         | `TransactionProcessingJob`     | `processPendingTransactions()`          |
| Gửi HOLD/POST/RELEASE sang auth         | `TransactionProcessingService` | `processNextTransactionStep()`          |
| Job worker                              | `PaymentWorkerPollingJob`      | `processUnfinishedPaymentAttempts()`    |
| Gửi payment hoặc tra cứu partner        | `PaymentWorkerService`         | `processNextPaymentStep()`              |
| Cập nhật balance và ghi sổ trong auth   | `AccountBalanceService`        | `executeBalanceCommand()`               |

Các repository dùng `findByOrderId()`, `createIfAbsent()`, `updatePaymentState()` và `markForRetry()`. `markForRetry()`
chỉ cập nhật thời điểm để lần polling sau xử lý tiếp, không tự chạy lại ngay và không tăng khoảng chờ.

| Topic                             | Ý nghĩa                           | Producer → consumer  |
|-----------------------------------|-----------------------------------|----------------------|
| `order.placed`                    | Sự kiện đã tạo đơn                | Order → Notification |
| `inventory.reserve_stock.command` | Lệnh giữ tồn kho cho đơn          | Order → Inventory    |
| `inventory.reserve_stock.reply`   | Sự kiện đã giữ tồn kho thành công | Inventory → Order    |

Biến môi trường tương ứng: `KAFKA_TOPIC_ORDER_PLACED`, `KAFKA_TOPIC_RESERVE_STOCK_COMMAND`,
`KAFKA_TOPIC_STOCK_RESERVED_EVENT`. Manifest nằm ở `kafka_gitops/topics.local.yaml`. Tên topic mới không tự chuyển
message từ topic cũ hoặc đổi topic đã lưu trong outbox: xử lý hết message đang chờ trước khi chuyển các service sang cấu
hình mới. Bản refactor này chưa thay đổi Kafka đang chạy.

Job hỗ trợ cấu hình `app.payment-order.poll-delay-ms`, `app.transaction.poll-delay-ms`,
`app.payment-worker.poll-delay-ms`; vẫn đọc `app.worker.delay-ms` làm giá trị dự phòng để cấu hình cũ tiếp tục hoạt
động.
