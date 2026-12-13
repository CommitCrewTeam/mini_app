# Luồng Order hiện tại (vẽ lại theo source)

> ⚠️ **Đã lỗi thời một phần.** Xem [place-order-full-flow.md](place-order-full-flow.md) (snapshot 2026-12-07) để có flow
> hiện tại: inventory publish cả `REJECTED`, payment_order/transaction không còn polling job, order_service không còn
> bảng
`order_payment`.

Đối chiếu source ngày **2026-12-03**. Port là giá trị mặc định trong `application.yml`, có thể override bằng biến môi
trường.

> **Tóm tắt 1 dòng:** `POST /api/v1/orders` chỉ tạo đơn `PENDING` + ghi outbox rồi trả về ngay. Tồn kho và thanh toán
> chạy tiếp bất đồng bộ qua Kafka và các job polling. Hiện **order chưa bao giờ tự chuyển sang `CONFIRMED`/`CANCELLED`
**.

## 1. Luồng chính: đặt hàng → giữ kho → tạo payment

```mermaid
sequenceDiagram
    autonumber
    actor U as User
    participant FE as Frontend
    participant GW as api_gateway (6002)
    participant O as order_service (6005)
    participant ODB as Order DB
    participant K as Kafka
    participant N as notification_service
    participant I as inventory_service (6004)
    participant IDB as Inventory DB
    participant R as Redis

    U->>FE: Bấm "Đặt hàng"
    FE->>GW: POST /order_service/api/v1/orders
    GW->>O: POST /api/v1/orders

    O->>O: Validate accountId là UUID + items không rỗng<br/>Tạo Order PENDING, total = Σ(item) + shippingFee

    O->>ODB: 1 transaction: INSERT orders + order_items<br/>+ order_outbox (order.placed, inventory.reserve_stock.command)
    ODB-->>O: COMMIT
    O-->>FE: 200 { orderId, status = PENDING }
    FE-->>U: Chuyển sang bước thanh toán

    Note over O,ODB: OrderOutboxPublishingJob chạy mỗi 1s<br/>SELECT ... FOR UPDATE SKIP LOCKED
    ODB->>K: publish order.placed (key = orderId)
    ODB->>K: publish inventory.reserve_stock.command (key = orderId)

    K-->>N: order.placed
    Note over N: Hiện chỉ in log, chưa gửi thông báo thật

    K->>I: inventory.reserve_stock.command
    I->>R: GET inventory:reserve-stock:v1:base64(orderId)
    alt Redis đã có fingerprint
        R-->>I: Trùng payload → bỏ qua, coi như đã xử lý
    else Chưa có
        I->>IDB: BEGIN<br/>INSERT stock_reservation(PROCESSING) ON CONFLICT DO NOTHING
        I->>IDB: SELECT phone ... FOR UPDATE (theo thứ tự id, chống deadlock)

        alt Thiếu hàng hoặc phone inactive
            I->>IDB: stock_reservation = REJECTED, COMMIT (không trừ kho)
            Note over I,ODB: Không publish reply thất bại<br/>→ order_service không biết → đơn kẹt PENDING
        else Đủ hàng
            I->>IDB: UPDATE phone SET stock = stock - qty<br/>+ INSERT stock_reservation_item
            I->>IDB: stock_reservation = RESERVED, COMMIT
            I->>K: inventory.reserve_stock.reply (RESERVED), đợi ACK tối đa 15s
        end
        I->>R: SET fingerprint (TTL 7 ngày) cho cả RESERVED và REJECTED
    end

    K->>O: inventory.reserve_stock.reply
    alt status = RESERVED
        O->>ODB: INSERT order_payment(order_id, PENDING)<br/>ON CONFLICT DO NOTHING
    else status = REJECTED
        Note over O: Listener bỏ qua → không có nhánh hủy đơn
    end
```

**Điểm quan trọng của nhánh này**

| Bước               | Đồng bộ / bất đồng bộ                  | Ghi chú                                             |
|--------------------|----------------------------------------|-----------------------------------------------------|
| Tạo order + outbox | Cùng transaction DB                    | `@Transactional` + outbox `Propagation.MANDATORY`   |
| Trả response       | Đồng bộ                                | Trả `PENDING` trước khi kho/payment xong            |
| Gửi Kafka          | Bất đồng bộ                            | Outbox relay, retry backoff tối đa 300s             |
| Reserve kho        | Bất đồng bộ qua Kafka                  | Không phải gọi HTTP đồng bộ lúc checkout            |
| Trừ kho            | Ngay lúc reserve                       | `phone.stock` bị trừ luôn, không có bước commit sau |
| Tạo payment        | Sau khi có `stock-reserved = RESERVED` | Tạo local `order_payment = PENDING`                 |

## 2. Luồng payment: chuỗi polling 4 tầng

```mermaid
sequenceDiagram
    autonumber
    participant OP as order_payment (Order DB)
    participant OJ as OrderPaymentTrackingService<br/>(poll 1s)
    participant PO as payment_order_service (6006)<br/>PaymentOrderPollingJob (poll 1s)
    participant TX as transaction_service (6014)<br/>TransactionProcessingJob (poll 1s)
    participant AU as auth_service (6003)
    participant PE as payment_worker_service (6015)<br/>PaymentWorkerPollingJob (poll 1s)
    participant P as SkippedPaymentPartnerAdapter (local bypass)

    loop OrderPaymentTrackingService
        OJ->>OP: SELECT status NOT IN (SUCCEEDED, FAILED) LIMIT 50
        alt status = PENDING
            OJ->>PO: POST /internal/v1/payment-orders (create, idempotent)
        else status khác
            OJ->>PO: GET /internal/v1/payment-orders/{orderId}
        end
        PO-->>OJ: PaymentView(status, holdId, ledgerTxnId)
        OJ->>OP: UPDATE status = status của payment_order
    end

    loop PaymentOrderPollingJob
        PO->>PO: SELECT status NOT IN (SUCCEEDED, FAILED) LIMIT 50
        alt PENDING / HOLD_PENDING
            PO->>TX: createTransaction / findByOrderId
            TX-->>PO: HOLD_PENDING | HELD | FAILED
        else PAYMENT_PENDING / PROCESSING / UNKNOWN
            PO->>PE: createPaymentAttempt / findByOrderId
            PE-->>PO: PENDING | PROCESSING | SUCCEEDED | FAILED | UNKNOWN
        else POST_PENDING / RELEASE_PENDING
            PO->>TX: requestPosting / requestRelease
            TX-->>PO: POST_PENDING | SUCCEEDED | RELEASE_PENDING | FAILED
        end
        PO->>PO: update status + holdId + ledgerTxnId
    end

    loop TransactionProcessingJob
        TX->>TX: SELECT status IN (HOLD_PENDING, POST_PENDING, RELEASE_PENDING)
        TX->>AU: POST HOLD / POST / RELEASE<br/>(Idempotency-Key = operationKey)
        AU-->>TX: AccountReply(succeeded, holdId, ledgerTxnId)
        TX->>TX: HOLD → HELD/FAILED<br/>POST → SUCCEEDED<br/>RELEASE → FAILED
    end

    loop PaymentWorkerPollingJob
        PE->>PE: SELECT status NOT IN (SUCCEEDED, FAILED)
        alt PENDING
            PE->>PE: markAsSentIfPending() (SENT)
            PE->>P: submitPayment() (timeout 5s)
        else SENT / UNKNOWN
            PE->>P: queryPaymentStatus() (timeout 5s)
        end
        P-->>PE: SUCCEEDED | FAILED | timeout → UNKNOWN
        PE->>PE: update status
    end
```

### 2.1. Trạng thái từng bảng

**`orders` (order_service)**

| Từ                      | Sự kiện                       | Sang        | Có code chạy?                 |
|-------------------------|-------------------------------|-------------|-------------------------------|
| —                       | `OrderAggregateRoot.create()` | `PENDING`   | Có                            |
| `PENDING`               | `confirm()`                   | `CONFIRMED` | **Không** — không nơi nào gọi |
| `PENDING` / `CONFIRMED` | `cancel()`                    | `CANCELLED` | **Không** — không nơi nào gọi |

**`order_payment` (order_service)** — bản mirror trạng thái của `payment_order`, được cập nhật bởi
`OrderPaymentTrackingService`.

**`payment_order` (payment_order_service)**

| Từ                       | Hành động           | Sang                                                          |
|--------------------------|---------------------|---------------------------------------------------------------|
| `PENDING`                | tạo transaction     | `HOLD_PENDING`                                                |
| `HOLD_PENDING`           | poll transaction    | `HOLD_PENDING` / `PAYMENT_PENDING` (HELD) / `FAILED`          |
| `PAYMENT_PENDING`        | tạo payment attempt | `PROCESSING`                                                  |
| `PROCESSING` / `UNKNOWN` | poll worker         | `PROCESSING` / `UNKNOWN` / `POST_PENDING` / `RELEASE_PENDING` |
| `POST_PENDING`           | request post        | `POST_PENDING` / `SUCCEEDED`                                  |
| `RELEASE_PENDING`        | request release     | `RELEASE_PENDING` / `FAILED`                                  |

**`payment_transaction` (transaction_service)**

| Từ                | Hành động             | Sang                                  |
|-------------------|-----------------------|---------------------------------------|
| `HOLD_PENDING`    | auth HOLD             | `HELD` (đủ tiền) / `FAILED`           |
| `HELD`            | payment_order request | `POST_PENDING` hoặc `RELEASE_PENDING` |
| `POST_PENDING`    | auth POST             | `SUCCEEDED`                           |
| `RELEASE_PENDING` | auth RELEASE          | `FAILED`                              |

**`payment_attempt` (payment_worker_service)**

| Từ                 | Hành động                              | Sang                                        |
|--------------------|----------------------------------------|---------------------------------------------|
| `PENDING`          | `markAsSentIfPending` + submit partner | `SENT` → `SUCCEEDED` / `FAILED` / `UNKNOWN` |
| `SENT` / `UNKNOWN` | query partner                          | `SUCCEEDED` / `FAILED` / `UNKNOWN`          |

### 2.2. auth_service xử lý tiền

`AccountBalanceService.executeBalanceCommand()` chạy **một transaction DB local**:

1. `INSERT account_inbox(message_id, operation_key, fingerprint)` để chống trùng; nếu trùng thì trả lại response đã lưu.
2. `HOLD`: tạo/tìm `ledger_hold`, khóa `account_balance` theo thứ tự `account_id`, kiểm tra
   `balance - held_amount >= amount`, rồi `held_amount += amount`.
3. `POST`: `balance -= amount`, `held_amount -= amount` ở tài khoản nguồn; `balance += amount` ở tài khoản settlement;
   ghi cặp bút toán DEBIT/CREDIT vào journal.
4. `RELEASE`: chỉ `held_amount -= amount`.
5. Ghi `ledger_operation` + lưu `AccountReply` vào `account_inbox.response` trước khi commit.

## 3. Bản đồ service / topic / job

| Thành phần               | Port | Vai trò                                                |
|--------------------------|------|--------------------------------------------------------|
| `api_gateway`            | 6002 | Route `/order_service/api/v1/**` → order_service       |
| `order_service`          | 6005 | Tạo order, outbox, mirror payment, API tra cứu payment |
| `inventory_service`      | 6004 | Reserve kho, Redis idempotency, publish reply          |
| `notification_service`   | —    | Consume `order.placed` (hiện chỉ log)                  |
| `payment_order_service`  | 6006 | Điều phối payment_order                                |
| `transaction_service`    | 6014 | Điều phối HOLD/POST/RELEASE sang auth                  |
| `auth_service`           | 6003 | Số dư, hold, ledger, journal                           |
| `payment_worker_service` | 6015 | Gọi payment partner (hiện là simulated)                |

| Topic                             | Producer → Consumer  | Ý nghĩa                      |
|-----------------------------------|----------------------|------------------------------|
| `order.placed`                    | Order → Notification | Đơn đã tạo                   |
| `inventory.reserve_stock.command` | Order → Inventory    | Lệnh giữ kho                 |
| `inventory.reserve_stock.reply`   | Inventory → Order    | Reply giữ kho **thành công** |

| Job                                                               | Delay mặc định | Việc làm                                            |
|-------------------------------------------------------------------|----------------|-----------------------------------------------------|
| `OrderOutboxPublishingJob`                                        | 1s             | Đẩy outbox lên Kafka                                |
| `OrderPaymentTrackingService.submitOrPollUnfinishedOrderPayments` | 1s             | Submit/poll payment_order, cập nhật `order_payment` |
| `PaymentOrderPollingJob`                                          | 1s             | Tiến từng bước payment_order                        |
| `TransactionProcessingJob`                                        | 1s             | Gọi auth cho HOLD/POST/RELEASE                      |
| `PaymentWorkerPollingJob`                                         | 1s             | Submit/poll partner                                 |

## 4. API liên quan

| Method | Path                          | Service       | Ghi chú                                             |
|--------|-------------------------------|---------------|-----------------------------------------------------|
| `POST` | `/api/v1/orders`              | order_service | Tạo đơn + outbox, trả `PENDING`                     |
| `POST` | `/api/v1/orders/preview`      | order_service | Gọi song song inventory + shipping + payment method |
| `GET`  | `/api/v1/orders/{id}/payment` | order_service | Đọc payment view từ payment_order_service           |

Lời gọi nội bộ giữa các service dùng HTTP trực tiếp (WebClient, timeout 5s), **không dùng Kafka cho luồng tiền**.

## 5. Những chỗ flow hiện tại bị đứt

1. **Hết hàng thì flow dừng im lặng.** Inventory lưu `REJECTED` nhưng chỉ publish reply khi `RESERVED`; order không nhận
   được nhánh thất bại.
2. **Order không bao giờ `CONFIRMED`/`CANCELLED`.** `confirm()` / `cancel()` tồn tại nhưng không được gọi. Payment xong
   chỉ làm `order_payment = SUCCEEDED`.
3. **Không có bước commit/release kho.** `phone.stock` bị trừ ngay lúc reserve. Nếu payment fail, kho không được trả
   lại; nếu payment thành công cũng không có bước "chốt" riêng.
4. **Không có timeout/expiry cho đơn treo.** Không có job hủy đơn `PENDING` quá hạn, không release stock.
5. **Tạm bỏ qua payment partner.** `SkippedPaymentPartnerAdapter` trả `SUCCEEDED` ngay trong process, không gọi dịch vụ
   bên ngoài.
6. **Kết quả tiền không quay về order.** Chuỗi dừng ở `payment_order`; chưa có event/callback `payment.succeeded` →
   `order.confirm()`.
7. **`POST /orders` chưa idempotent.** Gọi lại tạo đơn mới; idempotency hiện chỉ có ở command Order → Inventory.
8. **Giá và phí ship do client gửi.** Chưa có bước xác thực giá server-side qua pricing/product service.

## 6. Trạng thái mong muốn (để so sánh)

```text
PENDING ──(stock reserved + payment SUCCEEDED)──> CONFIRMED ──> (shipping/fulfillment)
   │
   ├──(stock REJECTED)──────────────> CANCELLED
   ├──(payment FAILED)──────────────> CANCELLED + release stock
   └──(quá hạn thanh toán / timeout)> CANCELLED + release stock
```

Các mũi tên trên **chưa được nối trong code hiện tại**; chúng là phần còn thiếu để flow order khép kín.
