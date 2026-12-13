# Place Order — Full Flow (source of truth)

> **Snapshot:** 2026-12-07, đối chiếu trực tiếp với code trong repo.
> **Mục đích:** mô tả đủ để người và AI khác đọc ra ngay: chỗ nào **sync**, chỗ nào **async**, chỗ nào **buffer**, *
*ordering** dựa trên gì, **idempotency** nằm ở đâu, và flow hiện còn **đứt** ở đâu.
>
> **Thay đổi lớn so với bản trước:** order_service **giữ kho đồng bộ qua HTTP** tới inventory_service; đã bỏ toàn bộ
> nhánh Kafka/outbox `inventory.reserve_stock.*`. `order.order_placed.command.notification` vẫn là outbox async cho
> notification. Topic dùng pattern `<sender>.<action>.<direction>.<receiver>` (dấu chấm, service/action dùng `_`).
> Worker
> command/reply có **3 partition** và listener chạy **3 consumer đồng thời**. order_service consume
`payment_order.payment_result.reply.order` để đóng saga và gọi inventory commit/release tương ứng.
>
> Tài liệu cũ `order-flow.md` / `order-flow-debug.md` / `order-sequence.puml` đã lỗi thời ở nhánh kho; file này thay thế
> phần place-order.

---

## 0. TL;DR

```text
POST /api/v1/orders
  ├─ SYNC + LOCAL_TX #1 (order_service):
  │    INSERT orders (PENDING) + order_items + order_outbox(order.order_placed.command.notification), COMMIT.
  │
  ├─ SYNC HTTP (order_service -> inventory_service):
  │    POST /internal/v1/stock-reservations  (timeout 5s)
  │    inventory giữ kho trong 1 transaction R2DBC, trả {"status":"RESERVED"|"REJECTED"}.
  │
  ├─ RESERVED  -> LOCAL_TX #2 (order_service):
  │    orders PENDING -> AWAITING_PAYMENT
  │    + INSERT order_outbox(order.create_payment.command.payment_order)
  │    + orders AWAITING_PAYMENT -> PAYMENT_PROCESSING
  │    -> trả client order PAYMENT_PROCESSING
  │
  ├─ REJECTED  -> LOCAL_TX #2: orders PENDING -> CANCELLED
  │    -> trả client order CANCELLED (HTTP 200)
  │
  └─ inventory lỗi/timeout -> HTTP 502 BAD_GATEWAY; order đã commit ở bước 1 nên nằm PENDING.

ASYNC OUTBOX: order_outbox -> Kafka
  └─ order.order_placed.command.notification -> notification_service (hiện chỉ log)

ASYNC OUTBOX: order_outbox -> Kafka
  └─ order.create_payment.command.payment_order -> payment_order_service

Kafka payment_order.execute_order.command.payment_worker (3 partition, key=orderId)
  -> payment_worker_service: 3 consumer đồng thời (concurrency=3), mỗi partition 1 consumer
  -> PaymentWorkerPollingJob state machine:
       PENDING/HOLD_PENDING -> transaction_service (HTTP) -> auth HOLD -> AUTHORIZATION_PENDING
       AUTHORIZATION_PENDING -> partner_service authorize (HTTP), chờ webhook -> AUTHORIZED
       AUTHORIZED -> CAPTURE_PENDING -> partner_service capture (HTTP), chờ webhook -> CAPTURED
       CAPTURED -> transaction_service POST -> auth POST (ledger + balance) -> SUCCEEDED
       decline/capture fail -> REVERSAL_PENDING -> transaction_service RELEASE -> auth RELEASE -> REVERSED
     mỗi transition + PaymentStatusChanged outbox commit cùng transaction.

partner_service callback (HTTP):
  -> POST /internal/v1/payment-attempts/{orderId}/partner-callback
  -> worker ghi nhận kết quả; polling job chạy tiếp bước kế.

payment_worker_outbox -> Kafka payment_worker.execute_order.reply.payment_order (3 partition)
  -> payment_order_service: inbox + applyWorkerStatus(sagaVersion).
  -> terminal SUCCEEDED/FAILED + payment_order update -> payment_order_outbox(OrderPaymentResult), commit cùng transaction.

payment_order.payment_result.reply.order -> order_service: inbox + CAS PAYMENT_PROCESSING -> CONFIRMED | CANCELLED.
  -> inventory commit (SUCCEEDED) hoặc release (FAILED); endpoint inventory idempotent.
Client xem payment qua GET /api/v1/orders/{id}/payment (order -> payment_order, HTTP sync).
```

---

## 1. Cách đọc tài liệu này

| Nhãn           | Nghĩa                                                                                                                       |
|----------------|-----------------------------------------------------------------------------------------------------------------------------|
| `SYNC_HTTP`    | Caller giữ connection và chờ response. Có timeout.                                                                          |
| `LOCAL_TX`     | Nhiều ghi DB trong **một** transaction local; commit xong mới sang bước sau.                                                |
| `ASYNC_OUTBOX` | Ghi ý định gửi message vào bảng outbox **cùng transaction nghiệp vụ**; job relay gửi Kafka sau. Đây là **buffer bền vững**. |
| `ASYNC_KAFKA`  | Consumer nhận message sau khi broker giao; không có caller chờ.                                                             |
| `ASYNC_POLL`   | Job chạy theo `@Scheduled`; đọc DB, xử lý tuần tự, không ai chờ.                                                            |
| `BUFFER`       | Nơi hấp thụ traffic/retry: outbox, Kafka, bảng state + `next_check_at`, batch poll.                                         |
| `ORDERING_KEY` | Khoá dùng để bảo toàn thứ tự (thường là `orderId`).                                                                         |
| `CAS`          | Compare-And-Set: `UPDATE ... WHERE status = expected AND version = expectedVersion`.                                        |
| `IDEMPOTENCY`  | Cơ chế chống xử lý trùng: inbox, unique key, operation key, deterministic ID, version guard.                                |

**Business key xuyên suốt:** `orderId`.
**Message ID xuyên suốt:** Kafka header `message_id` (bằng `outbox.id` ở hop tương ứng).
**Tiền tệ:** `long` minor units, `VND`.

---

## 2. Machine-readable flow spec (YAML)

Phần này cố ý viết theo cấu trúc cố định để AI/tool khác parse được mà không cần đọc diagram.

```yaml
flow:
  id: place_order
  snapshot: "2026-12-07"
  entrypoint: "POST /api/v1/orders"
  business_key: orderId
  client_response: "PAYMENT_PROCESSING when stock RESERVED, CANCELLED when REJECTED, 502 and order PENDING when inventory fails"
  money_path: "payment_worker -> transaction_service -> auth_service (sync HTTP at each hop)"

  hard_rules:
    - "Mỗi service chỉ ghi DB của mình; không distributed transaction."
    - "Stock được giữ đồng bộ qua HTTP, không còn command/reply Kafka giữa order và inventory."
    - "Không giữ DB transaction trong lúc gọi inventory HTTP."
    - "Outbox + business state commit cùng local transaction."
    - "Consumer chỉ commit Kafka offset sau khi local transaction commit."
    - "Kafka key = orderId cho mọi topic của flow này."
    - "Tiền dùng operationKey ổn định = '<orderId>:<hold|post|release>'."
    - "Partner authorize/capture được gọi lặp mỗi vòng poll cho tới khi webhook đổi state; partner giữ kết quả đầu nên gọi lặp an toàn."
    - "Reply payment cũ hơn bị chặn bởi sagaVersion."
    - "OrderPaymentResult chỉ được phát khi update payment_order thật sự đổi sang terminal; reply cũ không tạo event."
    - "Order đóng saga trong DB trước, rồi mới gọi inventory commit/release; settlement idempotent nên Kafka redelivery an toàn."

services:
  - {name: api_gateway,          port: 6002, role: "route /order_service/** -> order_service"}
  - {name: order_service,        port: 6005, db: order_service}
  - {name: inventory_service,    port: 6004, db: inventory_service}
  - {name: notification_service, port: 6012, db: none}
  - {name: payment_order_service,port: 6006, db: payment_order_service}
  - {name: payment_worker_service,port: 6015,db: payment_worker_service}
  - {name: partner_service,       port: 6016, role: "fake card network: async authorize/capture + callback"}
  - {name: transaction_service,  port: 6014, db: transaction_service}
  - {name: auth_service,         port: 6003, db: auth_service}

topics:
  - {name: order.order_placed.command.notification,     key: orderId, producer: order_service,         consumer: notification_service, partitions: 1}
  - {name: order.create_payment.command.payment_order, key: orderId, producer: order_service,         consumer: payment_order_service, partitions: 1}
  - {name: payment_order.create_payment.reply.order,   key: orderId, producer: none,                  consumer: none, partitions: 1, note: "legacy, unused"}
  - {name: payment_order.execute_order.command.payment_worker, key: orderId, producer: payment_order_service, consumer: payment_worker_service, partitions: 3}
  - {name: payment_worker.execute_order.reply.payment_order,   key: orderId, producer: payment_worker_service, consumer: payment_order_service, partitions: 3}
  - {name: payment_order.payment_result.reply.order,           key: orderId, producer: payment_order_service, consumer: order_service, partitions: 1}

steps:
  - id: S01
    phase: accept-order
    owner: order_service
    trigger: "Client POST /api/v1/orders"
    mode: [SYNC_HTTP, LOCAL_TX]
    transport: "HTTP (api_gateway -> order_service)"
    tx: "insert orders + order_items + order_outbox(order.order_placed.command.notification)"
    ordering: "một transaction; chưa đụng Kafka trong request"
    idempotency: "chưa có idempotency cho POST tạo order"
    buffer: "DB commit là barrier; order.order_placed.command.notification được relay async sau đó"
    next: [S02, S03]

  - id: S02
    phase: order-outbox-relay
    owner: order_service
    trigger: "OrderOutboxPublishingJob @Scheduled fixedDelay=1s"
    mode: [ASYNC_OUTBOX, ASYNC_POLL]
    transport: "DB -> Kafka"
    tx: "mỗi message: SELECT ... FOR UPDATE SKIP LOCKED -> Kafka send/wait ACK -> mark PUBLISHED (hoặc markForRetry)"
    batch: "tối đa 50 message/lần, concatMap tuần tự"
    ordering: "ORDER BY created_at, id LIMIT 1; mỗi lúc chỉ 1 message"
    idempotency: "outbox.id giữ nguyên khi retry; Kafka key=orderId"
    buffer: "order_outbox + next_attempt_at; backoff 2^min(attempts,8), cap 300s"
    next: [S03, S04]

  - id: S03
    phase: notification
    owner: notification_service
    trigger: "Kafka order.order_placed.command.notification"
    mode: [ASYNC_KAFKA]
    transport: "Kafka"
    tx: "không có"
    idempotency: "chưa có inbox; hiện chỉ in log"
    next: []

  - id: S04
    phase: reserve-stock
    owner: "order_service -> inventory_service"
    trigger: "Sau khi LOCAL_TX #1 commit"
    mode: [SYNC_HTTP, LOCAL_TX]
    transport: "Feign POST /internal/v1/stock-reservations (timeout 5s)"
    tx: >
      inventory: insert stock_reservation(PROCESSING) ON CONFLICT DO NOTHING
      + lock phones theo id tăng dần + deduct stock
      + insert stock_reservation_item + update status RESERVED/REJECTED.
      order: không giữ transaction trong lúc gọi HTTP.
    ordering: "items chuẩn hoá TreeMap theo phoneId; lock/trừ tuần tự theo id để tránh deadlock"
    idempotency: "PK stock_reservation.order_id + unique message_id + fingerprint SHA-256"
    buffer: "không có queue; HTTP timeout 5s ở caller"
    failure: "inventory lỗi/timeout -> order_service trả 502, order vẫn PENDING"
    next: [S05, S06]

  - id: S05
    phase: prepare-payment
    owner: order_service
    trigger: "S04 trả RESERVED"
    mode: [LOCAL_TX]
    transport: "R2DBC transaction"
    tx: >
      CAS orders PENDING->AWAITING_PAYMENT,
      append order.create_payment.command.payment_order vào order_outbox,
      CAS orders AWAITING_PAYMENT->PAYMENT_PROCESSING
    ordering: "CAS updateStatusIfIn chặn xử lý lặp"
    idempotency: "status CAS; nếu order đã khác PENDING/AWAITING_PAYMENT thì no-op"
    next: [S07]

  - id: S06
    phase: reject-stock
    owner: order_service
    trigger: "S04 trả REJECTED"
    mode: [LOCAL_TX]
    tx: "CAS orders PENDING->CANCELLED"
    idempotency: "CAS; nếu order đã khác PENDING thì no-op"
    next: []

  - id: S07
    phase: payment-order-intake
    owner: payment_order_service
    trigger: "Kafka order.create_payment.command.payment_order"
    mode: [ASYNC_KAFKA, LOCAL_TX]
    transport: "Kafka -> R2DBC transaction"
    tx: "inbox + payment_order.createIfAbsent(PENDING) + payment_order_outbox(worker command)"
    ordering: "outbox unique (aggregate_id, event_type); key=orderId"
    idempotency: "inbox + PK payment_order.id + payload equality check"
    next: [S08]

  - id: S08
    phase: payment-order-outbox-relay
    owner: payment_order_service
    trigger: "PaymentOrderOutboxPublishingJob @Scheduled fixedDelay=1s"
    mode: [ASYNC_OUTBOX, ASYNC_POLL]
    transport: "DB -> Kafka"
    tx: "lock 1 row -> send/wait ACK -> mark PUBLISHED/retry"
    batch: "tối đa 50/lần, tuần tự"
    ordering: "ORDER BY created_at, id; mỗi order hiện chỉ có 1 command"
    idempotency: "outbox.id; Kafka key=orderId"
    next: [S09]

  - id: S09
    phase: worker-intake
    owner: payment_worker_service
    trigger: "Kafka payment_order.execute_order.command.payment_worker (3 partition)"
    mode: [ASYNC_KAFKA, LOCAL_TX]
    transport: "Kafka concurrent listener (concurrency=3) -> R2DBC transaction"
    concurrency: "3 consumer, mỗi partition 1 consumer; key=orderId giữ thứ tự trong 1 order"
    tx: "inbox + payment_attempt.createIfAbsent(PENDING)"
    idempotency: "inbox + PK payment_attempt.id + payload equality check"
    next: [S10]

  - id: S10
    phase: worker-poll
    owner: payment_worker_service
    trigger: "PaymentWorkerPollingJob @Scheduled fixedDelay=1s"
    mode: [ASYNC_POLL]
    transport: "DB query"
    tx: "none (mỗi transition tự mở transaction riêng)"
    query: "status NOT IN ('SUCCEEDED','REVERSED','REFUNDED','FAILED') AND next_check_at <= now ORDER BY updated_at LIMIT 50"
    concurrency: "concatMap tuần tự; comment code yêu cầu 1 instance/job"
    buffer: "next_check_at: UNKNOWN +30s, còn lại +1s; lỗi -> markForRetry +5s"
    next: [S11, S12, S13, S14, S15]

  - id: S11
    phase: hold
    owner: "payment_worker_service -> transaction_service -> auth_service"
    trigger: "attempt PENDING hoặc HOLD_PENDING"
    mode: [SYNC_HTTP, LOCAL_TX]
    transport: "WebClient POST /internal/v1/transactions (5s) -> Feign HOLD (5s)"
    tx: "transaction: createIfAbsent(HOLD_PENDING) -> auth HOLD -> payment_transaction HELD/FAILED; worker: CAS attempt -> AUTHORIZATION_PENDING | HOLD_PENDING | FAILED + reply outbox"
    ordering: "CAS payment_attempt (status, version)"
    idempotency: "payment_transaction PK=orderId; auth account_inbox + operationKey 'orderId:hold' + deterministic holdId"
    next: [S12, S16]

  - id: S12
    phase: authorize-partner
    owner: payment_worker_service
    trigger: "attempt AUTHORIZATION_PENDING"
    mode: [SYNC_HTTP, LOCAL_TX]
    transport: "HttpPaymentPartnerAdapter authorize (5s), kết quả về qua POST /internal/v1/payment-attempts/{orderId}/partner-callback"
    tx: "poll gọi partner; callback CAS AUTHORIZATION_PENDING -> AUTHORIZED | REVERSAL_PENDING + reply outbox"
    ordering: "callback chỉ nhận khi status đúng bước chờ; CAS (status, version)"
    idempotency: "callback trùng/stale bị bỏ; một attempt chỉ ở AUTHORIZATION_PENDING một lần"
    next: [S13, S15, S16]

  - id: S13
    phase: capture-partner
    owner: payment_worker_service
    trigger: "attempt AUTHORIZED"
    mode: [SYNC_HTTP, LOCAL_TX]
    transport: "CAS AUTHORIZED -> CAPTURE_PENDING; HttpPaymentPartnerAdapter capture (5s), kết quả qua webhook"
    tx: "worker: CAS AUTHORIZED -> CAPTURE_PENDING + reply outbox; callback CAS CAPTURE_PENDING -> CAPTURED | REVERSAL_PENDING + reply outbox"
    ordering: "CAPTURE_PENDING chỉ được tạo sau AUTHORIZED; callback CAPTURE chỉ nhận ở CAPTURE_PENDING"
    idempotency: "CAS (status, version); callback trùng bị bỏ"
    next: [S14, S15, S16]

  - id: S14
    phase: post
    owner: "payment_worker_service -> transaction_service -> auth_service"
    trigger: "attempt CAPTURED"
    mode: [SYNC_HTTP, LOCAL_TX]
    transport: "WebClient POST /internal/v1/transactions/{id}/post (5s) -> Feign POST (5s)"
    tx: "transaction: CAS HELD->POST_PENDING -> auth POST -> payment_transaction SUCCEEDED; worker: CAS attempt -> POST_PENDING | SUCCEEDED + reply outbox"
    ordering: "requestSettlement CAS HELD->POST_PENDING; auth khóa hold rồi balance theo account_id"
    idempotency: "operationKey 'orderId:post'; account_inbox lưu response; transaction CAS"
    next: [S16]

  - id: S15
    phase: reverse-release
    owner: "payment_worker_service -> transaction_service -> auth_service"
    trigger: "attempt REVERSAL_PENDING"
    mode: [SYNC_HTTP, LOCAL_TX]
    transport: "WebClient POST /internal/v1/transactions/{id}/release (5s) -> Feign RELEASE (5s)"
    tx: "transaction: CAS HELD->RELEASE_PENDING -> auth RELEASE -> payment_transaction FAILED; worker: CAS attempt -> REVERSAL_PENDING | REVERSED + reply outbox"
    ordering: "requestSettlement CAS; POST và RELEASE không thể cùng thắng"
    idempotency: "operationKey 'orderId:release'; account_inbox; transaction CAS"
    next: [S16]

  - id: S16
    phase: worker-reply
    owner: payment_worker_service
    trigger: "mỗi transition ở S11-S15"
    mode: [ASYNC_OUTBOX]
    transport: "payment_worker_outbox -> Kafka payment_worker.execute_order.reply.payment_order (3 partition)"
    tx: "transition + reply outbox cùng local transaction"
    ordering: "outbox chặn version sau khi version trước còn PENDING; Kafka key=orderId"
    idempotency: "unique (aggregate_id, saga_version); version tăng đơn điệu"
    next: [S17]

  - id: S17
    phase: payment-order-apply-reply
    owner: payment_order_service
    trigger: "Kafka payment_worker.execute_order.reply.payment_order"
    mode: [ASYNC_KAFKA, LOCAL_TX]
    transport: "Kafka -> R2DBC transaction"
    tx: "inbox + applyWorkerStatus WHERE saga_version < :version AND status IN ('PENDING','PROCESSING','UNKNOWN')"
    ordering: "saga_version strict greater; UNKNOWN + PROCESSING giữ UNKNOWN; terminal không đổi"
    idempotency: "inbox + saga_version guard"
    next: [S18]

  - id: S18
    phase: publish-order-payment-result
    owner: payment_order_service
    trigger: "S17 update thật sự đổi sang terminal SUCCEEDED | FAILED"
    mode: [ASYNC_OUTBOX, ASYNC_POLL]
    transport: "payment_order_outbox -> Kafka payment_order.payment_result.reply.order (1 partition)"
    tx: "applyWorkerStatus + append OrderPaymentResult trong cùng local transaction"
    ordering: "unique (aggregate_id, event_type) giới hạn một OrderPaymentResult/order"
    idempotency: "updated == 0 hoặc status không terminal thì không append; message_id = outbox.id"
    buffer: "payment_order_outbox relay 1s, batch 50"
    next: [S19]

  - id: S19
    phase: order-close-saga-and-settle-stock
    owner: "order_service -> inventory_service"
    trigger: "Kafka payment_order.payment_result.reply.order"
    mode: [ASYNC_KAFKA, LOCAL_TX, SYNC_HTTP]
    transport: "Kafka -> order DB, rồi Feign POST /internal/v1/stock-reservations/{orderId}/commit|release (timeout 5s)"
    tx: >
      order: inbox(order.payment_result, event_id)
      + CAS PAYMENT_PROCESSING|AWAITING_PAYMENT -> CONFIRMED (SUCCEEDED) | CANCELLED (FAILED), commit.
      Sau commit mới gọi inventory; không giữ DB transaction trong lúc HTTP.
    ordering: "inbox quyết định event mới; settlement vẫn chạy lại trên mỗi redelivery"
    idempotency: "order inbox + status CAS; inventory commit/release idempotent"
    buffer: "Kafka at-least-once; listener .block() nên offset chỉ commit sau khi settlement xong"
    failure: "settlement lỗi -> throw -> DefaultErrorHandler retry vô hạn 1s, chặn partition"
    next: [S20]

  - id: S20
    phase: read-payment
    owner: "order_service -> payment_order_service"
    trigger: "Client GET /api/v1/orders/{id}/payment"
    mode: [SYNC_HTTP]
    transport: "Feign GET /internal/v1/payment-orders/{id} (timeout 5s)"
    tx: "read only"
    ordering: "không áp dụng"
    idempotency: "read only"
    next: []
```

---

## 3. End-to-end sequence

### 3.1. Đặt hàng → giữ kho đồng bộ → tạo payment command

```mermaid
sequenceDiagram
    autonumber
    actor C as Client
    participant GW as api_gateway :6002
    participant O as order_service :6005
    participant ODB as order DB
    participant I as inventory_service :6004
    participant IDB as inventory DB
    participant K as Kafka
    participant N as notification_service

    C->>GW: POST /order_service/api/v1/orders
    GW->>O: POST /api/v1/orders

    rect rgb(235, 245, 255)
    Note over O,ODB: SYNC + LOCAL TX #1 — commit trước khi gọi kho
    O->>O: validate customerId UUID, items, total > 0
    O->>ODB: INSERT orders (PENDING) + order_items
    O->>ODB: INSERT order_outbox (order.order_placed.command.notification)
    ODB-->>O: COMMIT
    end

    rect rgb(255, 235, 235)
    Note over O,I: SYNC HTTP — KHÔNG giữ DB transaction
    O->>I: POST /internal/v1/stock-reservations {orderId, items}
    Note over I,IDB: LOCAL TX (inventory)
    I->>IDB: insert stock_reservation(PROCESSING) ON CONFLICT DO NOTHING
    I->>IDB: lock phone theo id tăng dần (FOR UPDATE)
    alt thiếu hàng / phone inactive
        I->>IDB: status = REJECTED, COMMIT (không trừ kho)
        I-->>O: {"status":"REJECTED"}
    else đủ hàng
        I->>IDB: stock -= qty + insert stock_reservation_item
        I->>IDB: status = RESERVED, COMMIT
        I-->>O: {"status":"RESERVED"}
    end
    end

    alt RESERVED
        rect rgb(235, 255, 235)
        Note over O,ODB: LOCAL TX #2
        O->>ODB: CAS orders PENDING -> AWAITING_PAYMENT
        O->>ODB: INSERT order_outbox (order.create_payment.command.payment_order)
        O->>ODB: CAS orders AWAITING_PAYMENT -> PAYMENT_PROCESSING
        ODB-->>O: COMMIT
        end
        O-->>C: 200 { orderId, status=PAYMENT_PROCESSING }
    else REJECTED
        O->>ODB: CAS orders PENDING -> CANCELLED
        O-->>C: 200 { orderId, status=CANCELLED }
    else HTTP lỗi / timeout 5s
        O-->>C: 502 BAD_GATEWAY (order đã commit và vẫn PENDING)
    end

    rect rgb(255, 248, 225)
    Note over ODB,K: ASYNC OUTBOX — relay 1s, batch 50, tuần tự
    ODB->>K: order.order_placed.command.notification (key=orderId)
    end
    K->>N: order.order_placed.command.notification
    Note over N: hiện chỉ log, chưa gửi thông báo thật
```

### 3.2. Payment order → worker saga → kết quả về payment_order

```mermaid
sequenceDiagram
    autonumber
    participant K as Kafka
    participant PO as payment_order_service :6006
    participant PODB as payment_order DB
    participant W as payment_worker_service :6015
    participant WDB as worker DB
    participant TX as transaction_service :6014
    participant AU as auth_service :6003
    participant P as PaymentPartner<br/>(hiện simulated)

    K->>PO: order.create_payment.command.payment_order
    rect rgb(235, 245, 255)
    Note over PO,PODB: ASYNC KAFKA + LOCAL TX
    PO->>PODB: inbox + payment_order(PENDING)
    PO->>PODB: payment_order_outbox(StartPaymentCommand)
    end
    PODB->>K: payment_order.execute_order.command.payment_worker (relay, key=orderId)
    K->>W: payment_order.execute_order.command.payment_worker<br/>(3 partition / 3 consumer)
    rect rgb(235, 245, 255)
    Note over W,WDB: ASYNC KAFKA + LOCAL TX
    W->>WDB: inbox + payment_attempt(PENDING)
    end

    loop Mỗi 1s, tối đa 50 attempt, concatMap tuần tự
        W->>WDB: findUnfinished (next_check_at <= now)

        alt PENDING / HOLD_PENDING
            W->>TX: POST /internal/v1/transactions (sync, timeout 5s)
            rect rgb(255, 248, 225)
            Note over TX,AU: SYNC HTTP — transaction chờ auth COMMIT
            TX->>AU: HOLD (Feign, timeout 5s)
            AU-->>TX: HELD | FAILED
            end
            TX-->>W: PaymentView
            W->>WDB: CAS -> AUTHORIZATION_PENDING | HOLD_PENDING | FAILED + reply outbox
        else AUTHORIZATION_PENDING
            W->>P: requestAuthorization (sync, timeout 5s)
            Note over P,W: kết quả thật về qua webhook sau đó
            P->>W: POST /internal/v1/payment-attempts/{orderId}/partner-callback
            W->>WDB: CAS -> AUTHORIZED | REVERSAL_PENDING + reply outbox
        else AUTHORIZED
            W->>WDB: CAS AUTHORIZED -> CAPTURE_PENDING + reply outbox
        else CAPTURE_PENDING
            W->>P: requestCapture (sync, timeout 5s)
            Note over P,W: kết quả thật về qua webhook sau đó
            P->>W: POST /internal/v1/payment-attempts/{orderId}/partner-callback
            W->>WDB: CAS -> CAPTURED | REVERSAL_PENDING + reply outbox
        else CAPTURED
            W->>TX: POST /transactions/{id}/post (sync, timeout 5s)
            rect rgb(255, 248, 225)
            TX->>AU: POST (Feign, timeout 5s)
            AU-->>TX: POSTED | lỗi
            end
            TX-->>W: PaymentView
            W->>WDB: CAS -> POST_PENDING | SUCCEEDED + reply outbox
        else REVERSAL_PENDING
            W->>TX: POST /transactions/{id}/release (sync, timeout 5s)
            rect rgb(255, 248, 225)
            TX->>AU: RELEASE (Feign, timeout 5s)
            AU-->>TX: RELEASED | lỗi
            end
            TX-->>W: PaymentView
            W->>WDB: CAS -> REVERSED (hoặc giữ REVERSAL_PENDING) + reply outbox
        end
    end

    WDB->>K: payment_worker.execute_order.reply.payment_order (outbox relay, version order)
    K->>PO: PaymentStatusChanged
    rect rgb(235, 245, 255)
    Note over PO,PODB: ASYNC KAFKA + LOCAL TX
    PO->>PODB: inbox + applyWorkerStatus(sagaVersion)
    end
```

### 3.3. Kết quả cuối → đóng order saga → settle kho

```mermaid
sequenceDiagram
    autonumber
    participant K as Kafka
    participant PO as payment_order_service :6006
    participant PODB as payment_order DB
    participant O as order_service :6005
    participant ODB as order DB
    participant I as inventory_service :6004
    participant IDB as inventory DB

    rect rgb(235, 245, 255)
    Note over PO,PODB: ASYNC KAFKA + LOCAL TX (S17/S18)
    PO->>PODB: inbox(message_id) + applyWorkerStatus(sagaVersion)
    alt update > 0 và status terminal
        PO->>PODB: INSERT payment_order_outbox(OrderPaymentResult)
    else reply cũ / update = 0
        Note over PO: không ghi OrderPaymentResult
    end
    end

    PODB->>K: payment_order.payment_result.reply.order (key=orderId, message_id=outbox.id)
    K->>O: payment_order.payment_result.reply.order

    rect rgb(235, 255, 235)
    Note over O,ODB: LOCAL TX (S19) — đóng saga trước
    O->>ODB: inbox.insertIfAbsent(order.payment_result, message_id)
    O->>ODB: CAS PAYMENT_PROCESSING|AWAITING_PAYMENT -> CONFIRMED | CANCELLED
    ODB-->>O: COMMIT
    end

    rect rgb(255, 235, 235)
    Note over O,I: SYNC HTTP sau commit, KHÔNG giữ DB transaction
    alt status SUCCEEDED
        O->>I: POST /internal/v1/stock-reservations/{orderId}/commit
        I->>IDB: CAS RESERVED -> COMMITTED
        I-->>O: {"status":"COMMITTED"}
    else status FAILED
        O->>I: POST /internal/v1/stock-reservations/{orderId}/release
        I->>IDB: CAS RESERVED -> RELEASED
        I->>IDB: UPDATE phone SET stock = stock + quantity
        I-->>O: {"status":"RELEASED"} (hoặc "REJECTED" nếu chưa từng trừ kho)
    end
    Note over O: settlement lỗi -> throw -> Kafka redeliver, retry vô hạn mỗi 1s
    end
```

### 3.4. Client đọc trạng thái payment

```mermaid
sequenceDiagram
    autonumber
    actor C as Client
    participant O as order_service :6005
    participant PO as payment_order_service :6006

    C->>O: GET /api/v1/orders/{id}/payment
    O->>PO: GET /internal/v1/payment-orders/{id} (Feign, timeout 5s)
    PO-->>O: PaymentView(status, holdId, ledgerTxnId, sagaVersion, sagaState)
    O-->>C: PaymentView
```

> Đây là **read-through sync HTTP**. order_service không lưu bản mirror payment, không có `order_payment` polling.

---

## 4. Sync / Async — chốt theo từng hop

| Hop                                                                                    | Mode           | Caller chờ gì?                                                  | Timeout / retry                                                                               |
|----------------------------------------------------------------------------------------|----------------|-----------------------------------------------------------------|-----------------------------------------------------------------------------------------------|
| Client → API Gateway → order_service                                                   | `SYNC_HTTP`    | Chờ order DB commit + inventory HTTP + status/payment DB commit | Gateway response-timeout 120s                                                                 |
| order_service → order DB #1 (orders, items, `order.order_placed.command.notification`) | `LOCAL_TX`     | Chờ COMMIT                                                      | Rollback nếu bất kỳ insert lỗi                                                                |
| order_service → inventory_service                                                      | `SYNC_HTTP`    | Chờ stock result                                                | Timeout 5s; lỗi → 502, order PENDING                                                          |
| inventory_service → inventory DB                                                       | `LOCAL_TX`     | Chờ COMMIT                                                      | All-or-nothing                                                                                |
| order_service → order DB #2 (status + payment outbox)                                  | `LOCAL_TX`     | Chờ COMMIT                                                      | Chỉ chạy sau khi có stock result                                                              |
| order_outbox → Kafka (`order.order_placed.command.notification`)                       | `ASYNC_OUTBOX` | Không ai chờ                                                    | acks=all, idempotence; backoff cap 300s                                                       |
| order_outbox → Kafka (payment command)                                                 | `ASYNC_OUTBOX` | Không ai chờ                                                    | như trên                                                                                      |
| Kafka → notification_service                                                           | `ASYNC_KAFKA`  | Consumer xử lý                                                  | hiện chỉ log                                                                                  |
| Kafka → payment_order_service                                                          | `ASYNC_KAFKA`  | Consumer chờ local tx commit                                    | inbox + outbox cùng tx                                                                        |
| payment_order_outbox → Kafka                                                           | `ASYNC_OUTBOX` | Không ai chờ                                                    | relay 1s                                                                                      |
| Kafka → payment_worker_service                                                         | `ASYNC_KAFKA`  | 3 consumer chờ tạo attempt                                      | inbox + attempt cùng tx; concurrency=3                                                        |
| worker poll → transaction_service                                                      | `SYNC_HTTP`    | Worker chờ HTTP response                                        | WebClient timeout 5s; lỗi → markForRetry 5s                                                   |
| transaction_service → auth_service                                                     | `SYNC_HTTP`    | Transaction chờ auth COMMIT                                     | Feign timeout 5s                                                                              |
| worker → payment partner                                                               | `SYNC_HTTP`    | Worker chờ partner ACK; kết quả thật về qua webhook             | 5s; lỗi/timeout → `markForRetry` +5s, state giữ nguyên và poll gọi lặp mỗi 1s                 |
| worker_outbox → Kafka reply                                                            | `ASYNC_OUTBOX` | Không ai chờ                                                    | relay 1s; version ordering                                                                    |
| Kafka → payment_order (reply)                                                          | `ASYNC_KAFKA`  | Consumer chờ apply status                                       | inbox + version guard                                                                         |
| payment_order_outbox → Kafka (`payment_order.payment_result.reply.order`)              | `ASYNC_OUTBOX` | Không ai chờ                                                    | Chỉ append khi `payment_order` update thật sang terminal; unique `(aggregate_id, event_type)` |
| Kafka → order_service (payment result)                                                 | `ASYNC_KAFKA`  | Consumer chờ order CAS commit                                   | inbox `(order.payment_result, message_id)` + CAS status                                       |
| order_service → inventory_service (commit/release)                                     | `SYNC_HTTP`    | Chờ settlement result                                           | Timeout 5s; lỗi → throw → Kafka redelivery vô hạn mỗi 1s (chặn partition)                     |
| Client → order → payment_order (read)                                                  | `SYNC_HTTP`    | Chờ read                                                        | Feign/WebClient 5s                                                                            |

**Một câu:** request đặt hàng sync tới **order DB commit #1 + inventory HTTP + order DB commit #2**; notification và
toàn bộ thanh toán là async. Khi payment kết thúc, order đóng saga bằng consumer async rồi gọi inventory commit/release.
Bên trong worker, mỗi bước gọi transaction/auth/partner là **sync HTTP có timeout**.

---

## 5. Buffer / backpressure / chống quá tải

| Buffer                          | Nằm ở đâu        | Vai trò                                                                    | Giới hạn / tham số                                                                                                         |
|---------------------------------|------------------|----------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------|
| `order_outbox`                  | order DB         | Hấp thụ burst POST, tách API khỏi Kafka                                    | relay 1s, batch 50, `FOR UPDATE SKIP LOCKED`, backoff cap 300s                                                             |
| `payment_order_outbox`          | payment_order DB | Tách intake khỏi worker command                                            | relay 1s, batch 50                                                                                                         |
| `payment_worker_outbox`         | worker DB        | Tách state transition khỏi Kafka reply                                     | relay 1s, batch 50; **chặn version sau khi version trước còn PENDING**                                                     |
| Kafka topic                     | broker           | Buffer giữa producer/consumer                                              | `order.order_placed.command.notification` 1 partition; worker command/reply **3 partition**; retention 7 ngày; key=orderId |
| `stock_reservation`             | inventory DB     | Chống xử lý trùng; lưu fingerprint; trạng thái cuối `COMMITTED`/`RELEASED` | PK `order_id`; unique `message_id`; DB là authority                                                                        |
| `inbox` (order)                 | order DB         | Chống xử lý trùng `payment_order.payment_result.reply.order`               | PK `(consumer, event_id)`; ghi cùng transaction CAS order                                                                  |
| `payment_attempt.next_check_at` | worker DB        | Backpressure + retry lịch                                                  | `UNKNOWN`: +30s; trạng thái khác: +1s; lỗi: `markForRetry` +5s                                                             |
| `payment_attempt` batch         | worker DB        | Giới hạn việc mỗi vòng                                                     | `LIMIT 50`, `concatMap` tuần tự                                                                                            |
| Worker consumer                 | Kafka            | Xử lý song song 3 partition                                                | `concurrency=3`; key=orderId giữ thứ tự trong từng order                                                                   |
| Inbox                           | mỗi service      | Chống consumer xử lý trùng                                                 | PK `(consumer, event_id)`; ghi cùng transaction nghiệp vụ                                                                  |

**Điểm cần lưu ý về scale-out:**

- `PaymentWorkerPollingJob` comment ghi rõ **1 instance/job**. Query `findUnfinished` không dùng `SKIP LOCKED`, nên
  nhiều instance sẽ cùng đọc một row. CAS `(status, version)` cứu được việc transition, nhưng vẫn gọi
  transaction/partner dư. Muốn scale ngang phải thêm claim/lease hoặc `SKIP LOCKED`.
- Outbox relay dùng `FOR UPDATE SKIP LOCKED` nên nhiều instance an toàn hơn.
- Worker command/reply có 3 partition; một instance chạy 3 consumer sẽ dùng hết 3 partition. Nhiều instance vẫn an toàn
  vì cùng consumer group và key=orderId.
- `OrderPaymentResultListener` chạy `.block()` và gọi inventory HTTP ngay trong listener. Settlement lỗi làm record chưa
  được ack; `DefaultErrorHandler` của order_service dùng `FixedBackOff(1000ms, UNLIMITED_ATTEMPTS)` nên partition bị
  chặn cho tới khi inventory trả thành công.

---

## 6. Ordering — đảm bảo ở đâu, không đảm bảo ở đâu

| Hop                            | Cơ chế ordering                                                                                                                            | Đảm bảo                                                                                 | Không đảm bảo                                                                 |
|--------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------|-----------------------------------------------------------------------------------------|-------------------------------------------------------------------------------|
| Trong một order DB transaction | Insert tuần tự                                                                                                                             | orders/items/outbox commit nguyên tử                                                    | —                                                                             |
| order_outbox relay             | `ORDER BY created_at, id LIMIT 1`                                                                                                          | Mỗi lúc chỉ 1 message được lock/gửi                                                     | Thứ tự giữa nhiều message cùng `created_at`                                   |
| Kafka                          | key = `orderId`                                                                                                                            | Trong **cùng topic**, cùng key vào cùng partition → giữ thứ tự nếu producer gửi tuần tự | Thứ tự **giữa các topic** khác nhau                                           |
| Inventory items                | `TreeMap` theo `phoneId`, `concatMap`                                                                                                      | Lock/trừ theo id tăng dần, tránh deadlock; all-or-nothing                               | —                                                                             |
| Order nhận stock result        | không có message; HTTP response                                                                                                            | Kết quả đến đúng caller của order đó                                                    | Retry HTTP có thể reserve lại (idempotent theo orderId+messageId+fingerprint) |
| payment_order intake           | inbox + outbox unique `(aggregate_id, event_type)`                                                                                         | Một worker command/order                                                                | —                                                                             |
| Worker intake                  | inbox + PK attempt                                                                                                                         | Một attempt/order                                                                       | —                                                                             |
| Worker saga transition         | `UPDATE ... WHERE id AND status AND version`                                                                                               | Chỉ một transition thắng tại một version                                                | Hai poller có thể cùng đọc; kẻ thua bị CAS chặn                               |
| Worker reply outbox            | `NOT EXISTS earlier PENDING version`                                                                                                       | Reply version N không vượt version N-1                                                  | —                                                                             |
| payment_order apply reply      | `WHERE saga_version < :version`                                                                                                            | Chỉ nhận version mới hơn; terminal không đổi                                            | —                                                                             |
| Order payment result           | inbox + CAS status                                                                                                                         | Mỗi event chỉ update order một lần; order terminal không đổi                            | Settlement chạy lại mỗi redelivery nhưng inventory idempotent                 |
| Money (auth)                   | `operationKey = orderId:action`, deterministic holdId/messageId, `account_inbox`, `ledger_hold FOR UPDATE`, balance lock theo `account_id` | Cùng operation trả lại response đã lưu; POST/RELEASE không thể cùng thắng               | Retry có thể gọi lại nhưng không double-charge                                |
| POST vs RELEASE                | `payment_transaction.requestSettlement WHERE status='HELD'`                                                                                | Chỉ một trong hai thắng                                                                 | —                                                                             |
| Partner authorize/capture      | gọi lặp mỗi vòng poll; partner `computeIfAbsent` theo `(operation, orderId)`; callback chỉ nhận đúng status chờ                            | Gọi lặp không tạo giao dịch mới; callback trùng bị bỏ                                   | Kết quả cuối phụ thuộc webhook; webhook không về thì state đứng yên           |

---

## 7. State machines

### 7.1. `orders` (order_service)

```text
PENDING
  ├─ stock RESERVED (sync HTTP) ──> AWAITING_PAYMENT ──> PAYMENT_PROCESSING
  ├─ stock REJECTED (sync HTTP) ──> CANCELLED
  └─ inventory HTTP lỗi ──────────> giữ PENDING (client nhận 502)

PAYMENT_PROCESSING
  ├─ OrderPaymentResult SUCCEEDED ─> CONFIRMED + inventory commit
  └─ OrderPaymentResult FAILED ────> CANCELLED + inventory release
```

| Từ                   | Sự kiện              | Sang                                      | Code |
|----------------------|----------------------|-------------------------------------------|------|
| —                    | `placeOrder`         | `PENDING`                                 | Có   |
| `PENDING`            | inventory `RESERVED` | `AWAITING_PAYMENT` → `PAYMENT_PROCESSING` | Có   |
| `PENDING`            | inventory `REJECTED` | `CANCELLED`                               | Có   |
| `PENDING`            | inventory HTTP lỗi   | `PENDING` (không đổi)                     | Có   |
| `PAYMENT_PROCESSING` | payment `SUCCEEDED`  | `CONFIRMED`                               | Có   |
| `PAYMENT_PROCESSING` | payment `FAILED`     | `CANCELLED`                               | Có   |

Ghi chú:

- Listener chấp nhận cả `AWAITING_PAYMENT` (order tạo trước khi có listener) và `PAYMENT_PROCESSING`.
- Inbox `(order.payment_result, message_id)` chặn update lặp; settlement kho vẫn được gọi lại trên mỗi redelivery.
- Settlement chạy **sau** transaction DB: `commit` chỉ chấp nhận `COMMITTED`, `release` chấp nhận `RELEASED` hoặc
  `REJECTED`.

### 7.2. `stock_reservation` (inventory_service)

```text
PROCESSING -> RESERVED -> COMMITTED   (payment SUCCEEDED)
           \-> REJECTED               (thiếu hàng, không trừ kho)
RESERVED -> RELEASED                  (payment FAILED, cộng lại kho)
```

- Khóa theo `order_id` (PK), `message_id` unique, `fingerprint = SHA-256(orderId + normalized items)`.
- `insertProcessingIfAbsent` quyết định xử lý mới hay trả kết quả cũ.
- Cùng `orderId` nhưng payload khác fingerprint → lỗi idempotency (HTTP 400).
- `commit`: `COMMITTED` trả lại ngay; `RESERVED -> COMMITTED`; trạng thái khác → conflict.
- `release`: `RELEASED` trả lại ngay; `REJECTED` trả lại ngay (không có gì để hoàn); chỉ `RESERVED -> RELEASED` rồi mới
  cộng lại `phone.stock`. CAS thua thì đọc lại, nếu đã `RELEASED` thì không cộng lần hai.

### 7.3. `payment_attempt` (payment_worker_service)

```text
PENDING
  ├─ HOLD result HELD ────────> AUTHORIZATION_PENDING
  ├─ HOLD result HOLD_PENDING ─> HOLD_PENDING (retry)
  └─ HOLD result FAILED ──────> FAILED

AUTHORIZATION_PENDING
  ├─ webhook AUTHORIZED ──────> AUTHORIZED
  └─ webhook DECLINED ────────> REVERSAL_PENDING

AUTHORIZED ──> CAPTURE_PENDING ──(webhook CAPTURED)──> CAPTURED
                                 (webhook FAILED) ───> REVERSAL_PENDING

CAPTURED ── transaction POST ──> POST_PENDING ──> SUCCEEDED

REVERSAL_PENDING ── transaction RELEASE ──> REVERSED
```

- Transaction trả `POST_PENDING` thì worker giữ `POST_PENDING` (poll lại); trả `SUCCEEDED` thì worker sang `SUCCEEDED`.
- Transaction trả `FAILED` cho release → worker map thành `REVERSED`; còn `RELEASE_PENDING` thì giữ `REVERSAL_PENDING`.

Mỗi transition:

- CAS `(status, version)`.
- Tăng `version`.
- Ghi `PaymentStatusChanged` vào `payment_worker_outbox` **cùng transaction**.
- `next_check_at`: `UNKNOWN` +30s, còn lại +1s.
- Callback partner chỉ đổi state khi attempt đang đúng bước chờ (`AUTHORIZATION_PENDING` hoặc `CAPTURE_PENDING`);
  callback trùng/bẩn bị bỏ.

### 7.4. `payment_order` (payment_order_service)

```text
PENDING -> PROCESSING -> SUCCEEDED
                     \-> FAILED
        \-> UNKNOWN -> SUCCEEDED | FAILED
```

Quy tắc SQL:

- Chỉ nhận `saga_version` **lớn hơn** version hiện tại.
- Chỉ update khi status hiện tại thuộc `PENDING | PROCESSING | UNKNOWN`.
- `UNKNOWN` + reply `PROCESSING` → giữ `UNKNOWN` (không regress).
- `SUCCEEDED | FAILED` là terminal, không đổi.
- `sagaState` giữ chi tiết bước (ví dụ `AUTHORIZED`, `CAPTURED`, `REVERSED`).

### 7.5. `payment_transaction` (transaction_service)

```text
HOLD_PENDING -> HELD -> POST_PENDING -> SUCCEEDED
     |            \-> RELEASE_PENDING -> FAILED
     \-> FAILED
```

- `requestSettlement` chỉ `HELD -> POST_PENDING | RELEASE_PENDING`.
- `updatePaymentState` chỉ cho các cặp hợp lệ:
    - `HOLD_PENDING -> HELD | FAILED`
    - `POST_PENDING -> SUCCEEDED`
    - `RELEASE_PENDING -> FAILED`

### 7.6. Auth money state

- `HOLD`: `ledger_hold` `HOLD_PENDING` → `HELD`; `account_balance.held_amount += amount`.
- `POST`: `HELD` → `POSTED`; source `balance -= amount`, `held_amount -= amount`; settlement `balance += amount`; ghi
  journal DEBIT/CREDIT; trả `ledgerTxnId`.
- `RELEASE`: `HELD` → `RELEASED`; `held_amount -= amount`.

---

## 8. Idempotency / exactly-once-ish — từng lớp

| Lớp                           | Cơ chế                                                                                             | Chống được gì                                                 |
|-------------------------------|----------------------------------------------------------------------------------------------------|---------------------------------------------------------------|
| HTTP POST order               | **Chưa có**                                                                                        | Gọi lại tạo order mới (gap); retry sau 502 cũng tạo order mới |
| Order → Inventory (HTTP)      | `stock_reservation` PK + unique `message_id` + fingerprint                                         | Retry cùng order trả kết quả cũ; payload khác bị từ chối      |
| payment_order intake          | inbox + PK + payload equality                                                                      | Command trùng / payload conflict                              |
| Worker intake                 | inbox + PK + payload equality                                                                      | Command trùng / payload conflict                              |
| Worker transitions            | CAS version                                                                                        | Hai poller/retry không transition đè                          |
| Worker reply                  | unique `(aggregate_id, saga_version)` + outbox version gate                                        | Reply trùng/đảo version                                       |
| payment_order apply           | `saga_version <` + status guard                                                                    | Reply cũ/đến muộn                                             |
| Order payment result consume  | inbox `(order.payment_result, message_id)` + CAS status                                            | Kafka redelivery/event trùng không đổi order lần hai          |
| Inventory commit              | CAS `RESERVED -> COMMITTED`; `COMMITTED` trả lại ngay                                              | Commit lặp không đổi gì                                       |
| Inventory release             | `RELEASED`/`REJECTED` trả lại ngay; CAS `RESERVED -> RELEASED` trước khi restock; CAS thua đọc lại | Release lặp/concurrent không cộng `phone.stock` hai lần       |
| transaction create            | PK `orderId` + payload equality                                                                    | Tạo transaction trùng                                         |
| transaction HOLD/POST/RELEASE | deterministic `operationKey`, `holdId`, `messageId`; auth `account_inbox`                          | Double charge / double release                                |
| Auth POST vs RELEASE          | `ledger_hold FOR UPDATE`, state check, `requestSettlement` CAS                                     | Hai settlement cùng thắng                                     |
| Partner                       | partner `computeIfAbsent` theo `(operation, orderId)`; callback chỉ nhận ở đúng status chờ         | Worker gọi lặp không tạo giao dịch mới                        |

**Delivery semantics thực tế:** at-least-once ở mọi hop async, với idempotent receiver. Không có exactly-once xuyên
service. Outbox relay có thể publish trùng nếu crash sau broker ACK trước khi mark PUBLISHED; inbox xử lý.

---

## 9. Failure / compensation matrix

| Lỗi                                                                   | Ai phát hiện   | Hành vi hiện tại                            | Kết quả                                                                                                     |
|-----------------------------------------------------------------------|----------------|---------------------------------------------|-------------------------------------------------------------------------------------------------------------|
| Order DB insert/outbox lỗi                                            | order_service  | transaction rollback                        | Client nhận lỗi, không có order/message                                                                     |
| Kafka down lúc relay `order.order_placed.command.notification`        | outbox job     | markForRetry, backoff 2^n cap 300s          | Message nằm DB, gửi lại sau                                                                                 |
| Inventory hết hàng                                                    | inventory      | reservation `REJECTED`                      | order `CANCELLED`, client nhận 200                                                                          |
| Inventory HTTP lỗi/timeout                                            | order_service  | map sang `BAD_GATEWAY`                      | Client nhận 502; order đã commit và ở `PENDING`                                                             |
| Inventory DB lỗi                                                      | inventory      | transaction rollback                        | HTTP 500; order_service trả 502, order `PENDING`                                                            |
| order_service crash sau LOCAL_TX #1, trước khi gọi kho                | —              | order `PENDING`, không có reservation       | Gap: cần retry/job riêng                                                                                    |
| order_service crash sau RESERVED, trước LOCAL_TX #2                   | —              | stock đã giữ, order `PENDING`               | Gap: retry cùng orderId an toàn nhờ idempotency kho                                                         |
| payment_order intake lỗi                                              | listener       | rollback inbox + payment_order + outbox     | Kafka redeliver                                                                                             |
| Worker HOLD timeout                                                   | worker         | HTTP 5s timeout → job `markForRetry` +5s    | Attempt giữ `PENDING`/`HOLD_PENDING`, retry cùng operation key                                              |
| HOLD insufficient funds / partner fail                                | auth / partner | worker RELEASE rồi reply `FAILED` terminal  | payment_order `FAILED` → `payment_order.payment_result.reply.order` → order `CANCELLED` + inventory release |
| Partner timeout / lỗi HTTP                                            | worker         | `markForRetry` +5s, state giữ nguyên        | Poll gọi lại; partner idempotent theo `(operation, orderId)`                                                |
| Partner FAILED                                                        | worker         | callback → `REVERSAL_PENDING`               | Gọi transaction RELEASE → auth release                                                                      |
| POST lỗi                                                              | transaction    | giữ `POST_PENDING`, trả lỗi                 | Worker retry cùng operation key                                                                             |
| RELEASE lỗi                                                           | transaction    | giữ `RELEASE_PENDING`, trả lỗi              | Worker retry                                                                                                |
| Worker reply outbox lỗi                                               | relay          | markForRetry                                | Reply đến muộn, version guard vẫn đúng                                                                      |
| Reply đến sai thứ tự                                                  | payment_order  | `saga_version` guard                        | Reply cũ bị bỏ                                                                                              |
| payment_order consumer lỗi                                            | listener       | rollback inbox + status                     | Kafka redeliver                                                                                             |
| Order payment result listener lỗi DB                                  | order listener | rollback inbox + CAS order                  | Kafka redeliver                                                                                             |
| Order payment result: update order xong, inventory commit/release lỗi | order listener | transaction DB đã commit, sau đó HTTP throw | Throw → Kafka redeliver vô hạn 1s; lần sau inbox bỏ update order nhưng vẫn gọi lại settlement               |
| Inventory release gặp reservation `REJECTED`                          | inventory      | trả `REJECTED`                              | Order coi là hợp lệ; không có stock để hoàn                                                                 |
| Inventory settlement trả status lạ                                    | order listener | `IllegalStateException`                     | Kafka redeliver; cần can thiệp tay nếu kéo dài                                                              |

**Không có DLQ tự động** trong các listener đang xem; lỗi poison/không phục hồi sẽ retry mãi và chặn partition.
`OrderPaymentResultListener` của order_service dùng `FixedBackOff(1000ms, UNLIMITED_ATTEMPTS)`, nên settlement lỗi sẽ
retry vô hạn tại chỗ. Outbox retry vô hạn nhưng có backoff.

---

## 10. Những chỗ flow hiện tại bị đứt / nợ kỹ thuật

1. **Đã nối (2026-12-07):** order_service consume `payment_order.payment_result.reply.order`, CAS
   `PAYMENT_PROCESSING -> CONFIRMED | CANCELLED`; inbox chống trùng theo `message_id`.
2. **Đã nối (2026-12-07):** sau payment result, order_service gọi inventory `commit` khi `SUCCEEDED` hoặc `release` khi
   `FAILED`; cả hai endpoint idempotent.
3. **Không có timeout/expiry cho order treo.** Không có job hủy order `PENDING`/`PAYMENT_PROCESSING` quá hạn, không
   release stock.
4. **Inventory lỗi giữa chừng để lại order `PENDING` mồ côi.** LOCAL_TX #1 đã commit trước khi gọi kho; nếu HTTP fail,
   client nhận 502 nhưng order vẫn tồn tại.
5. **RETRY POST /orders không idempotent.** Gọi lại tạo order mới; idempotency hiện chỉ có ở inventory reservation.
6. **Crash sau khi kho đã RESERVED nhưng trước LOCAL_TX #2** để lại stock bị giữ cho order `PENDING`; cần job retry/đối
   soát.
7. **Partner là service giả lập.** `partner_service` nhận authorize/capture, sleep 1 giây rồi gọi webhook worker; worker
   dùng `HttpPaymentPartnerAdapter`, không gọi card network thật.
8. **Giá và phí ship do client gửi.** Chưa validate server-side qua pricing/product.
9. **Notification chỉ log**, chưa có inbox dedupe, chưa gửi thật.
10. **Không có API đọc trạng thái order** (chỉ có `GET /{id}/payment`); client không biết order đã confirm/cancel.
11. **`payment_order.findPendingPaymentOrders()` còn trong port nhưng không còn job dùng** — dead code sau khi bỏ
    polling.
12. **Worker poll chưa an toàn multi-instance.** Comment yêu cầu 1 instance; query không `SKIP LOCKED`/lease.
13. **`payment_order.create_payment.reply.order` là topic legacy không còn producer/consumer.** Vẫn khai báo trong
    `kafka_gitops/topics.local.yaml` để tương thích.
14. **Webhook partner không về** → attempt kẹt `AUTHORIZATION_PENDING`/`CAPTURE_PENDING`; chưa có timeout job đẩy sang
    `REVERSAL_PENDING`.
15. **Settlement kho lỗi kéo dài chặn partition.** `OrderPaymentResultListener` retry vô hạn 1s tại chỗ, không có
    DLQ/job riêng hay cảnh báo.

---

## 11. File map — đọc code theo đúng thứ tự

| Bước                                                 | File                                                                                                   |
|------------------------------------------------------|--------------------------------------------------------------------------------------------------------|
| API entry                                            | `order_service/.../adapter/inbound/rest/OrderController.java`                                          |
| Tạo order + gọi kho + outbox                         | `order_service/.../app/service/PlaceOrderApplicationService.java`                                      |
| Ghi outbox `order.order_placed.command.notification` | `order_service/.../adapter/outbound/messaging/OrderOutboxAdapter.java`                                 |
| Ghi outbox payment command                           | `order_service/.../adapter/outbound/messaging/PaymentCommandAdapter.java`                              |
| Relay order outbox                                   | `order_service/.../app/job/OrderOutboxPublishingJob.java`                                              |
| Order state + payment command                        | `order_service/.../app/service/OrderPaymentTrackingService.java`                                       |
| Gọi kho sync                                         | `order_service/.../adapter/outbound/client/InventoryClient.java`                                       |
| Endpoint giữ kho sync                                | `inventory_service/.../adapter/inbound/rest/StockReservationController.java`                           |
| Logic giữ kho                                        | `inventory_service/.../app/service/ReserveStockService.java`                                           |
| Commit/release reservation                           | `inventory_service/.../app/service/StockReservationSettlementService.java`                             |
| Payment order intake                                 | `payment_order_service/.../adapter/inbound/messaging/CreatePaymentCommandListener.java`                |
| Payment order state                                  | `payment_order_service/.../adapter/outbound/persistence/r2dbc/PaymentOrderReactiveRepository.java`     |
| Relay payment order outbox                           | `payment_order_service/.../app/job/PaymentOrderOutboxPublishingJob.java`                               |
| Worker intake (3 consumer)                           | `payment_worker_service/.../adapter/inbound/messaging/StartPaymentCommandListener.java`                |
| Worker concurrent factory                            | `payment_worker_service/.../config/PaymentWorkerConcurrentConsumerConfiguration.java`                  |
| Worker poll                                          | `payment_worker_service/.../adapter/inbound/job/PaymentWorkerPollingJob.java`                          |
| Worker saga                                          | `payment_worker_service/.../app/service/PaymentWorkerService.java`                                     |
| Worker CAS + retry                                   | `payment_worker_service/.../adapter/outbound/persistence/r2dbc/PaymentAttemptReactiveRepository.java`  |
| Worker reply relay                                   | `payment_worker_service/.../app/job/PaymentWorkerOutboxPublishingJob.java`                             |
| Payment order apply reply                            | `payment_order_service/.../adapter/inbound/messaging/PaymentWorkerReplyListener.java`                  |
| Order close saga                                     | `order_service/.../adapter/inbound/messaging/OrderPaymentResultListener.java`                          |
| Order stock settlement                               | `order_service/.../app/service/OrderPaymentTrackingService.java`                                       |
| Order inbox                                          | `order_service/.../adapter/outbound/persistence/r2dbc/OrderInboxAdapter.java`                          |
| Transaction saga                                     | `transaction_service/.../app/service/TransactionProcessingService.java`                                |
| Transaction CAS                                      | `transaction_service/.../adapter/outbound/persistence/r2dbc/PaymentTransactionReactiveRepository.java` |
| Auth money                                           | `auth_service/.../app/service/AccountBalanceService.java`                                              |
| Partner fake                                         | `partner_service/.../service/PartnerService.java`                                                      |
| Partner worker adapter                               | `payment_worker_service/.../adapter/outbound/rest/HttpPaymentPartnerAdapter.java`                      |
| Partner webhook                                      | `payment_worker_service/.../adapter/inbound/rest/PaymentPartnerCallbackController.java`                |
| Batch import approve                                 | `order_service/.../adapter/outbound/persistence/jdbc/BlockingOrderBatchImportRepositoryAdapter.java`   |
| Kafka topics                                         | `kafka_gitops/topics.local.yaml`                                                                       |

---

## 12. Trace nhanh một đơn

Grep/log theo `orderId` là đủ xuyên suốt. Các mốc nên xem:

```text
order_service.orders.status
order_service.order_outbox(status, attempts, next_attempt_at, last_error, topic)
order_service.inbox(consumer, event_id)          # consumer = order.payment_result
inventory_service.stock_reservation(order_id, status, message_id, fingerprint)
inventory_service.stock_reservation_item(order_id)
inventory_service.phone(id, stock, version)
payment_order_service.payment_order(status, saga_version, saga_state, hold_id, ledger_txn_id)
payment_order_service.payment_order_outbox(status)
payment_worker_service.payment_attempt(status, version, next_check_at, hold_id, ledger_txn_id)
payment_worker_service.payment_worker_outbox(aggregate_id, saga_version, status)
transaction_service.payment_transaction(status, hold_id, ledger_txn_id)
auth_service.ledger_hold(id=deterministic holdId)
auth_service.account_inbox(message_id, operation_key, fingerprint, response)
auth_service.account_balance(account_id)
```

`holdId` deterministic:

```text
holdId = UUID.nameUUIDFromBytes(("account-hold:" + orderId).getBytes(UTF_8))
```

`operationKey`:

```text
<orderId>:hold
<orderId>:post
<orderId>:release
```

---

## 13. Trạng thái hiện tại sau khi đóng saga

```text
PENDING
  ├─ stock RESERVED ─> AWAITING_PAYMENT ─> PAYMENT_PROCESSING
  │                                           ├─ payment SUCCEEDED ─> CONFIRMED + inventory commit
  │                                           └─ payment FAILED ────> CANCELLED + inventory release
  ├─ stock REJECTED ────────────────────────────────────────────────> CANCELLED
  ├─ inventory lỗi ─────────────────────────────────────────────────> giữ PENDING (chưa retry tự động)
  └─ quá hạn thanh toán ───────────────────────────────────────────> chưa có job expiry
```

Order confirm/cancel và inventory commit/release theo payment result **đã được nối**; settlement lỗi được Kafka
redelivery gọi lại (idempotent). Job retry order `PENDING` sau lỗi kho, job expiry thanh toán và timeout webhook partner
vẫn chưa có.
