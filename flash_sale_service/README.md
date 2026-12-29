# Flash Sale backend MVP

One immutable campaign sells one Inventory phone SKU. Flash Sale owns promotion quota and price;
Inventory remains the only owner of physical stock. Orders use the existing payment/shipping saga.
Shipping is free for this MVP. Campaign quota does not preallocate warehouse stock.

## Run locally

The root Docker Compose database initializer now includes `flash_sale_service`. Existing PostgreSQL
installations need that database created once with the same owner as the other services. Liquibase
creates the tables on startup. Start the existing Order, Inventory and payment dependencies first.

```powershell
.\gradlew.bat :flash_sale_service:bootRun
```

Default URL: `http://localhost:6019`; gateway prefix:
`http://localhost:6002/flash_sale_service`. Configure `ORDER_SERVICE_URL`, `FLASH_SALE_R2DBC_URL`,
`FLASH_SALE_JDBC_URL`, `DB_USER`, `DB_PASSWORD`, and `FLASH_SALE_HOLD_TTL` as needed.

Create a campaign using a real, active Inventory phone ID and a seeded payment account:

```powershell
$flashBase = 'http://localhost:6019/api/v1/flash-sales'
$campaignBody = @{
    phoneId = 9; unitPrice = 10000; quota = 100; perCustomerLimit = 2
    startsAt = [DateTimeOffset]::UtcNow.AddMinutes(-1).ToString('o')
    endsAt = [DateTimeOffset]::UtcNow.AddHours(1).ToString('o')
} | ConvertTo-Json
$campaign = Invoke-RestMethod -Method Post -Uri $flashBase -ContentType 'application/json' -Body $campaignBody
$purchase = Invoke-RestMethod -Method Post -Uri "$flashBase/$($campaign.data.id)/purchases" `
    -Headers @{ 'Idempotency-Key' = 'demo-purchase-1' } -ContentType 'application/json' `
    -Body '{"accountId":11,"quantity":1}'
Invoke-RestMethod -Uri "$flashBase/purchases/$($purchase.data.id)?accountId=11"
```

Repeat the same purchase key to recover its result. Reusing a key with a different campaign or quantity
returns 409. `202` means a durable reservation exists; only `COMMITTED` confirms the sale. Requests do
not supply the price. The reservation persists its price/phone snapshot before any remote call.

## Consistency and recovery

Admission locks the campaign row inside a PostgreSQL transaction, then checks total held/sold units
and units for the customer. The partial usage index includes `HELD`, `PROCESSING` and `COMMITTED`.
Every admission follows this lock protocol; settlement only removes usage or leaves it unchanged.
The unique `(customer_id, request_key)` constraint protects retries. Database time decides whether
the campaign is open after acquiring the lock. No Redis stock counter or distributed lock is needed.

```text
HELD       -> PROCESSING  (dispatch starts before expiresAt)
HELD       -> RELEASED    (expires before dispatch)
PROCESSING -> COMMITTED   (Order confirms payment and stock settlement)
PROCESSING -> RELEASED    (Order confirms cancellation and stock release)
```

`PROCESSING` is committed before calling Order. Its deterministic key is `flash:{reservationId}`.
The worker retries up to 50 due reservations per pass; normal polling is 10 seconds, failure backoff
is 30 seconds. Retries can run on multiple instances because Order creation and settlement are
idempotent. There is no database transaction held across HTTP.

Only an unstarted `HELD` reservation expires automatically. Once an Order call might have happened,
an elapsed deadline cannot prove payment failed. `PROCESSING` retains quota until Order returns a
terminal outcome. A permanently unavailable payment dependency therefore requires investigation;
this MVP does not implement payment cancellation/refund after a deadline. `last_error` and the
recovery index support inspection; no Redis TTL silently loses reservation state.

Related Order fixes:

- A lost inventory response preserves `PENDING`; replay retries the same stock reservation.
- A same-key insert race uses `ON CONFLICT DO NOTHING`, then compares the persisted payload.
- Inventory commit/release completes before the payment result updates Order and publishes shipment.

## Verification

```powershell
.\gradlew.bat :flash_sale_service:test :order_service:test
k6 run -e CAMPAIGN_ID=<campaign-uuid> -e ACCOUNT_IDS=11,12 flash_sale_service/mytest/k6/flash-sale-load.js
```

`FlashSaleConcurrencyTest` requires Docker and is skipped when Docker is unavailable. It exercises
actual PostgreSQL locks, customer limits, concurrent idempotency, expiry and stale settlement replies.
Unit/HTTP tests cover campaign boundaries, overflow, retry after timeout, server-controlled prices,
required keys, invalid quantity, and stock settlement ordering.
`FlashSaleApplicationTest` also boots the actual server and Liquibase against PostgreSQL;
`OrderIdempotencyTest` checks simultaneous inserts against the real Order migrations.

Inspect these invariants in the Flash Sale database after a load run (both queries must return no rows):

```sql
SELECT c.id FROM flash_campaign c JOIN flash_reservation r ON r.campaign_id = c.id
WHERE r.status <> 'RELEASED'
GROUP BY c.id HAVING SUM(r.quantity) > c.quota;

SELECT c.id, r.customer_id FROM flash_campaign c JOIN flash_reservation r ON r.campaign_id = c.id
WHERE r.status <> 'RELEASED'
GROUP BY c.id, r.customer_id HAVING SUM(r.quantity) > c.per_customer_limit;
```

## MVP limits

The repository currently bypasses authentication for development. Account IDs are supplied by the
caller, and campaign creation is not admin-protected. Bind purchases to verified identity and add
admin authorization before public exposure; a caller-provided ID cannot enforce a real-person limit.

This implementation has no UI, Redis cache, gateway rate limiter, campaign editing, dedicated stock
allocation, or payment refund workflow. Campaign row locking is the correctness baseline and may
become a hot-row bottleneck. Measure PostgreSQL contention and latency before adding Redis admission
control. The k6 script accepts 409 as expected business rejection and does not equate 202 with payment
success. Infrastructure-dependent end-to-end/load verification must run against the complete stack.
