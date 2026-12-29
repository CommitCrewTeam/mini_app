# Order API Contract

Service: `order_service`
Base URL: `http://localhost:6005/api/v1/orders`
Stack: Spring WebFlux + Spring Cloud OpenFeign + Spring Kafka

All responses are wrapped in the shared `ApiResponse<T>` (from the `common` module):

```json
{
  "success": true,
  "code": "200",
  "message": null,
  "data": {
    "id": 1,
    "customerId": 1,
    "items": [
      {
        "productId": "p-1",
        "quantity": 2,
        "unitPrice": 15000000
      }
    ],
    "shippingFee": 20000,
    "totalAmount": 30020000,
    "status": "PENDING",
    "createdAt": "2026-08-28T13:49:51.829777400Z",
    "updatedAt": "2026-08-28T13:49:51.829777400Z"
  },
  "timestamp": "2026-08-28T13:49:51.829777400Z"
}
```

## POST /api/v1/orders

Place an order. The optional `Idempotency-Key` header goes into `CreateOrderCommand`.
`OrderRestMapper` translates the request into a plain
`CreateOrderCommand` (no business logic); `PlaceOrderApplicationService` builds the
`OrderAggregateRoot` (via `Order.create(customerId, shippingFee)` then
`addItem(...)` for each line), validates it, persists it, and publishes the event.

```bash
curl -s -w "\nHTTP %{http_code}\n" -X POST http://localhost:6005/api/v1/orders \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: cart-7f1c-001" \
  -d '{
    "customerId": 1,
    "shippingFee": 20000,
    "items": [
      { "productId": "p-1", "quantity": 2, "unitPrice": 15000000 }
    ]
  }'
```

### Header `Idempotency-Key` (optional)

The client picks the key and reuses it for every retry of the same order. Rules:

- Max 64 characters, trimmed. An empty header counts as no key.
- One order per key (`orders.idempotency_key`, unique partial index).
- A replay with the same key resumes an existing `PENDING` order using the same inventory reservation
  key. Later states are returned without restarting checkout. Unique constraints and guarded payment
  transitions prevent duplicate stock deductions and payment commands.
- An inventory timeout preserves `PENDING` with an error; it does not prove that stock was rejected.
  Retry the same key to resolve the outcome. Flash Sale also retries through its durable recovery worker.
- The same key with a different order body is `409 CONFLICT`.
- Orders created by batch import and other internal paths have no key (`NULL`).

Request body (`OrderRequest`):

| Field       | Type    | Required | Note                                       |
|-------------|---------|----------|--------------------------------------------|
| customerId  | long    | yes      | must be positive                          |
| shippingFee | long    | yes      | money in VND, must be >= 0                 |
| items       | array   | yes      | at least 1 item required (see below)       |
| items[].productId | string | yes  | must not be blank                          |
| items[].quantity  | integer | yes | must be > 0                                |
| items[].unitPrice | long    | yes | money in VND, must be >= 0                 |

### Success — 200 OK

The order is created as `status = PENDING` (database-generated numeric `id`, timestamps server-generated) and
persisted by `OrderPersistenceAdapter` (R2DBC over `OrderEntity`/`OrderItemEntity`, schema
managed by Liquibase) together with a `order.order_placed.command.notification` outbox row, in one local transaction.
After that commit, `PlaceOrderApplicationService` calls inventory_service synchronously.
A `RESERVED` result moves the order to `PAYMENT_PROCESSING` and appends a payment command;
`REJECTED` moves it to `CANCELLED`. The `OrderPlacedEvent` payload is a dedicated event
object, never the domain aggregate. The outbox relay publishes it to `order.order_placed.command.notification`
(fire-and-forget) for notification_service.

`totalAmount` is computed by the aggregate: `SUM(quantity * unitPrice) + shippingFee`.

Response `200 OK` — `ApiResponse<OrderResponse>`:

```json
{
  "success": true,
  "code": "200",
  "message": null,
  "data": {
    "id": 1,
    "customerId": 1,
    "items": [
      {
        "productId": "p-1",
        "quantity": 2,
        "unitPrice": 15000000
      }
    ],
    "shippingFee": 20000,
    "totalAmount": 30020000,
    "status": "PENDING",
    "createdAt": "2026-08-28T13:49:51.829777400Z",
    "updatedAt": "2026-08-28T13:49:51.829777400Z"
  },
  "timestamp": "2026-08-28T13:49:51.829777400Z"
}
```

### Invalid domain data — 400 Bad Request

Domain invariants (thrown as `AppException(ErrorCode.BAD_REQUEST, message)`, handled
by the shared `GlobalExceptionHandler`): empty items, missing or non-positive `customerId`,
`shippingFee < 0`, blank `productId`, `quantity <= 0`, `unitPrice < 0`.

```json
{
  "success": false,
  "code": "BAD_REQUEST",
  "message": "Order must have at least one item to be placed",
  "data": null,
  "timestamp": "2026-08-28T13:49:51.829777400Z"
}
```

## POST /api/v1/orders/preview

Preview an order before placing it. Returns, per line item, the enriched catalog
data (name/detail/active/stock) fetched live from `inventory_service` via the
batch endpoint `/api/v1/phones/by-ids`, plus active shipping/payment options from
`shipping_service` and `payment_service`. `PreviewOrderApplicationService`
orchestrates the three downstream calls in parallel (CompletableFuture) and joins.

Request body (`OrderRequest` — same shape as `POST /api/v1/orders`; `shippingFee`
is accepted but **ignored** for preview):

```bash
curl -s -w "\nHTTP %{http_code}\n" -X POST http://localhost:6005/api/v1/orders/preview \
  -H "Content-Type: application/json" \
  -d '{
    "customerId": 1,
    "shippingFee": 0,
    "items": [
      { "productId": "1", "quantity": 2, "unitPrice": 30000000 },
      { "productId": "2", "quantity": 1, "unitPrice": 25000000 }
    ]
  }'
```

| Field             | Type    | Required | Note                                                   |
|-------------------|---------|----------|--------------------------------------------------------|
| customerId        | long    | yes      | must be positive                                      |
| shippingFee       | long    | ignored  | parsed by `OrderRequest`, not used in preview          |
| items             | array   | yes      | at least 1 item required                               |
| items[].productId | string  | yes      | must parse to a phone id (`Long`) to resolve inventory |
| items[].quantity  | integer | yes      | must be > 0                                            |
| items[].unitPrice | long    | yes      | money in VND, must be >= 0                             |

### Success — 200 OK

`detail` is the `JSONB` column of the `phones` row as a raw `Map`, `available =
active && stock >= quantity`. `subtotal = SUM(quantity * unitPrice)`, and
`totalAmount = subtotal` (no shipping fee applied in preview).

```json
{
  "success": true,
  "code": "200",
  "message": null,
  "data": {
    "customerId": 1,
    "items": [
      {
        "productId": "1",
        "quantity": 2,
        "unitPrice": 30000000,
        "name": "iPhone 15 Pro Max",
        "detail": { "brand": "Apple", "color": "Natural Titanium", "storage": "256GB" },
        "active": true,
        "stock": 25,
        "available": true
      },
      {
        "productId": "2",
        "quantity": 1,
        "unitPrice": 25000000,
        "name": "Samsung Galaxy S24 Ultra",
        "detail": { "brand": "Samsung", "color": "Titanium Gray", "storage": "512GB" },
        "active": true,
        "stock": 18,
        "available": true
      }
    ],
    "shippingOptions": [
      { "code": "STANDARD", "name": "Standard Delivery", "baseFee": 15000 },
      { "code": "EXPRESS", "name": "Express Delivery", "baseFee": 30000 },
      { "code": "SAME_DAY", "name": "Same Day Delivery", "baseFee": 45000 }
    ],
    "paymentOptions": [
      { "code": "COD", "name": "Cash on Delivery" },
      { "code": "VNPAY", "name": "VNPay" },
      { "code": "MOMO", "name": "Momo E-Wallet" },
      { "code": "VISA", "name": "Credit / Debit Card" }
    ],
    "subtotal": 85000000,
    "totalAmount": 85000000
  },
  "timestamp": "2026-09-02T13:58:57.508+07:00"
}
```

### Missing / inactive inventory — available=false

If a `productId` does not resolve (unknown id or not parseable), the item
responses with `null` name/detail, `active=false`, `stock=0`, `available=false`
(`PreviewOrderApplicationService` fills defaults); it is still included in the items list.

```json
{
  "success": true,
  "code": "200",
  "message": null,
  "data": {
    "customerId": 1,
    "items": [
      {
        "productId": "XXX",
        "quantity": 1,
        "unitPrice": 1000000,
        "name": null,
        "detail": null,
        "active": false,
        "stock": 0,
        "available": false
      }
    ],
    "shippingOptions": [],
    "paymentOptions": [],
    "subtotal": 1000000,
    "totalAmount": 1000000
  },
  "timestamp": "2026-09-02T13:58:57.508+07:00"
}
```

### Invalid domain data — 400 Bad Request

Empty `items` triggers the same domain check as place-order (`AppException` /
`BAD_REQUEST`). Shipping/payment options are only populated when the
downstream services are reachable and return active rows.

## Domain rules (OrderAggregateRoot)

- Payment tracking uses `orders.status`: `PENDING` (inventory call not completed) →
  `AWAITING_PAYMENT` (publishing after a successful sync reservation) → `PAYMENT_PROCESSING` →
  `CONFIRMED` (payment succeeded) or `CANCELLED` (payment failed).
  Stock is now reserved **synchronously over HTTP**: after the local order transaction commits,
  order_service calls `POST /internal/v1/stock-reservations` with a 5s timeout. On `RESERVED`,
  a second DB transaction moves the order to `PAYMENT_PROCESSING` and inserts a JSON
  `PaymentCommand` into `order_outbox`. On `REJECTED`, the order moves from `PENDING` to
  `CANCELLED` without creating a payment command. On an inventory HTTP failure, the request
  returns `BAD_GATEWAY` (502) and the already-committed order stays `PENDING`.
  The existing outbox job publishes to `order.create_payment.command.payment_order`, keyed by `orderId`, after commit.
  Configure the topic in both services with `KAFKA_TOPIC_CREATE_PAYMENT_COMMAND`.
  Payment-order consumes the command and persists it idempotently by `orderId`.
  Order does not poll payment. Asynchronous completion requires a callback/event to update
  the order's final status; that callback/event is not implemented yet.
  Stale payment responses do not reset an order's state.
- Manual domain transitions: `PENDING --confirm()--> CONFIRMED`,
  `PENDING --cancel()--> CANCELLED`, `CONFIRMED --cancel()--> CANCELLED`.
- Invalid state transitions throw `AppException` with `ErrorCode.CONFLICT`
  (e.g. modifying items after `PENDING`, confirming without items, cancelling an
  already-cancelled order).
- `totalAmount()` is always computed; there is no setter.

## Notes

- Kafka topic: `app.kafka.topics.order-placed` (default `order.order_placed.command.notification`).
- **Preview** (`POST /api/v1/orders/preview`) reads live data from
  `inventory_service` (`GET /api/v1/phones/by-ids`), `shipping_service`
  (`GET /api/v1/shipping-methods`) and `payment_service`
  (`GET /api/v1/payment-methods`) via Feign clients, run in parallel.
  The place-order flow reserves stock synchronously through inventory_service after the order
  transaction commits; stock is validated before the client receives a non-error result.
- Domain Event and Outbox are not implemented yet; persistence **is** implemented
  via JPA (`OrderPersistenceAdapter` + `OrderEntity`/`OrderItemEntity`) with the
  schema managed by Liquibase (`db/changelog`).
- Errors use the shared `AppException(ErrorCode, message)` from `common`. The
  `code` field in the response is just the category (`BAD_REQUEST`, `NOT_FOUND`,
  `CONFLICT`, `INTERNAL_ERROR`, ...) and maps 1:1 to the HTTP status via
  `ErrorCode`; the domain never knows about HTTP or Spring. The `message` carries
  the specific detail callers care about.
- Responses expose **`OrderResponse` (REST DTO) only**; the domain
  `OrderAggregateRoot`/`OrderItem`/`MoneyValue` are never serialized to clients.
  Money fields are flattened to `long` (VND).
- `id`, `createdAt`, `updatedAt`, `totalAmount` are server-generated; they must
  NOT be sent in the request.
- Architecture is hexagonal (mirrors `inventory_service`): `OrderController`
  (adapter/inbound) → `OrderRestMapper` (request → `CreateOrderCommand`) →
  `CreateOrderUseCase` (app/port/inbound) → `PlaceOrderApplicationService`
  (app/service, builds the aggregate + orchestrates) → `PlaceOrderDomainService`
  (domain) + `SaveOrderPort`/`LoadOrderPort` (app/port/outbound, implemented by
  `OrderPersistenceAdapter`) + `PublishOrderEventPort` (app/port/outbound,
  `OrderKafkaProducer`).
- Domain naming follows DDD role suffixes: `OrderAggregateRoot` (aggregate),
  `OrderItem` (domain entity), `MoneyValue` (value object); the JPA row mappings
  use a separate `OrderEntity`/`OrderItemEntity` in the persistence adapter.
## Inventory reservation update (2026-12-07)

Order creation writes a transactional outbox message for `order.order_placed.command.notification`, commits the order, then
reserves stock **synchronously** over HTTP (`POST /internal/v1/stock-reservations`, timeout 5s).
There is no `inventory.reserve_stock.*` Kafka hop anymore. `productId` must be a positive numeric
Inventory `phone.id` string (for example `"1"`); the old `"p-1"` examples above are illustrative
and are no longer valid inventory identifiers.

Inventory deduplicates by `order_id` primary key, unique `message_id`, and a payload fingerprint,
all inside one R2DBC transaction. Retrying the same reservation returns the stored status; reusing
the same order ID with different items fails. A successful reservation replies `RESERVED`, a
stock/inactive-phone failure replies `REJECTED`. Stock is deducted at reservation time; commit or
release after payment is still not implemented. See `docs/flow/order_flow1/place-order-full-flow.md`
for the current end-to-end flow.

## Batch order import

Base path: `/api/v1/orders/imports`.

| Method | Path | Request | Success |
|---|---|---|---|
| POST | `/api/v1/orders/imports` | multipart `file` (`.csv`, max 20 MB) | 202, `data = importId` |
| GET | `/api/v1/orders/imports?page=0&size=20` | — | 200, paged imports |
| GET | `/api/v1/orders/imports/{importId}?page=0&size=20` | — | 200, header + draft rows |
| POST | `/api/v1/orders/imports/{importId}/approve` | — | 202, `data = importId` |
| POST | `/api/v1/orders/imports/{importId}/execute` | — | 202, `data = { importId, pendingOrders }` |

CSV header and columns:

```csv
accountId,productId,quantity,unitPrice,shippingFee,saga_step_fail
3,1,2,1000,20000,PAYMENT
3,1,1,1000,20000,PAYMENT|SHIPPING
3,1,1,1000,20000,
```

- One row is one single-item order. `accountId` must be a positive numeric auth account ID.
- `productId` must be a positive numeric inventory `phone.id`.
- `quantity > 0`, `unitPrice >= 0`, `shippingFee >= 0`.
- The upload job validates the file into `order_batch_draft`; any bad row fails the
  whole upload and the import becomes `UPLOAD_FAILED`.
- Approval only converts every draft into a `PENDING` order (`orders` + `order_items`,
  `orders.batch_id = importId`). It does not reserve stock, create a payment command, or write
  an outbox message.
- Execute runs the post-creation `place_order` work for the import. It accepts only an import in
  `APPROVE_SUCCEEDED` or `APPROVE_FAILED`, loads the `PENDING` orders where
  `orders.batch_id = importId`, and runs `inventory.reserve`, then the payment command or
  cancellation, in the background. The response returns the number of orders accepted for the
  run; orders that fail stay `PENDING` and can be executed again. A second execute for the same
  import while a run is active returns `409`.
- Import states: `UPLOAD_IN_PROGRESS`, `UPLOAD_FAILED`, `PENDING`,
  `APPROVE_IN_PROGRESS`, `APPROVE_SUCCEEDED`, `APPROVE_FAILED`.
- Draft states: `PENDING`, `APPROVED`, `FAILED`.


### Optional saga failure metadata

`POST /api/v1/orders` accepts `"saga_step_fail": ["PAYMENT", "SHIPPING"]`.
The field is also returned on orders and batch drafts. Missing/null means `[]`.
Only `PAYMENT` and `SHIPPING` are allowed; duplicate values are removed and order is normalized.

The optional sixth CSV column is `saga_step_fail`. Use `PAYMENT`, `SHIPPING`,
`PAYMENT|SHIPPING`, or a blank cell. Quoted `"PAYMENT,SHIPPING"` is also accepted.
Existing five-column CSV files remain supported. Invalid step names fail the upload.

`orders.saga_step_fail` and `order_batch_draft.saga_step_fail` use PostgreSQL `text[]`,
NOT NULL with an empty-array default. Approval copies the draft values to the order.
The same JSON field accompanies stock reservation commands, order-placed events,
payment commands, worker status events, final order payment results, transaction/auth
balance commands, and partner requests/callbacks. Payment-order, worker and transaction
persist it so reads/retries retain the values.

These values are metadata only: they do not yet trigger payment/shipping failures or
add a shipping saga. The existing payment-result stock compensation is unchanged.
Schema changes are in the original changelogs per repository convention; an already
initialized development database needs a schema reset before running this version.
