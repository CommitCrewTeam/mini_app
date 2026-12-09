# partner_service

Dịch vụ giả lập đối tác bên ngoài — demo **Strategy + Context-driven** gọn nhất có thể.

## Một endpoint duy nhất

```
POST /api/v1/partner
```

`payment_worker_service` và `shipping_service` đều bắn nguyên order message vào đây.
`action` quyết định payment hay shipping; `partner` quyết định strategy nào được chọn.

```
Order message (action + partner + orderId + ...)
        │
        ▼
PartnerStrategyFactory.resolve(request)   ← chọn strategy theo code lúc runtime
        │
        ▼
new PartnerContext(strategy).process(request)   ← context delegate
        │
        ▼
VnPayPaymentPartner / MomoPaymentPartner / GhnShipperPartner / GhtkShipperPartner
        │
        ▼
process() in log vui vui + trả PartnerResult
```

## Strategy

```java
public interface PartnerStrategy {
    String code();
    String displayName();
    PartnerType type();
    PartnerResult process(PartnerRequest request);
}
```

- `PaymentPartner` xử lý `AUTHORIZE`, `CAPTURE` (trả kết quả qua callback).
- `ShipperPartner` xử lý `CREATE`, `TRACK`, `CANCEL`.
- Request/result dùng chung: `PartnerRequest` / `PartnerResult`, nên một endpoint là đủ.

| Nhóm | Code | Class |
|---|---|---|
| Payment | `VNPAY` | `VnPayPaymentPartner` |
| Payment | `MOMO` | `MomoPaymentPartner` |
| Shipping | `GHN` | `GhnShipperPartner` |
| Shipping | `GHTK` | `GhtkShipperPartner` |

`process()` chỉ giả lập và in log:

```
💳 VNPAY giữ tiền đơn order-1 | 12345 VND
📱 MOMO trừ ví đơn order-2 | 50000 VND
🚚 GHN nhận đơn order-3 | giao cho An | phí 35000 | tracking GHN...
```

## Context

```java
public class PartnerContext {
    private PartnerStrategy strategy;

    public PartnerContext(PartnerStrategy strategy) { this.strategy = strategy; }
    public void set(PartnerStrategy strategy) { this.strategy = strategy; }
    public PartnerResult process(PartnerRequest request) { return strategy.process(request); }
}
```

`PartnerStrategyFactory` chỉ lookup theo `code`; `PartnerContext` giữ strategy và delegate.
Thêm partner mới chỉ cần thêm một class `@Component implements PaymentPartner` hoặc
`ShipperPartner`, không sửa controller/service.

## Request / Response

`PartnerRequest` nhận được cả order message; field nào không dùng thì bỏ trống.

```json
POST /api/v1/partner
{
  "action": "AUTHORIZE",
  "partner": "MOMO",
  "orderId": "order-1",
  "amount": 12345,
  "currency": "VND",
  "callbackUrl": "http://localhost:6015/internal/v1/payment-attempts/order-1/partner-callback"
}
```

```json
POST /api/v1/partner
{
  "action": "CREATE",
  "partner": "GHN",
  "orderId": "order-1",
  "receiverName": "Nguyen Van A",
  "receiverPhone": "0909000111",
  "address": "123 Demo Street",
  "weightGram": 1500,
  "codAmount": 500000
}
```

Response dùng chung một shape:

```json
{
  "partner": "GHN",
  "action": "CREATE",
  "status": "READY_TO_PICK",
  "referenceId": null,
  "trackingCode": "GHN...",
  "fee": 35000,
  "estimatedDays": 2,
  "message": "..."
}
```

- Payment (`AUTHORIZE`, `CAPTURE`) trả `status = AUTHORIZATION_PENDING` / `CAPTURE_PENDING`
  kèm `referenceId`, rồi callback kết quả thật về `callbackUrl` sau `callback-delay-ms`.
- Shipping (`CREATE`, `TRACK`, `CANCEL`) trả kết quả ngay.

Bỏ `partner` sẽ dùng default: `partner.default-payment` (`VNPAY`) hoặc
`partner.default-shipper` (`GHN`) tuỳ `action`.

## Caller

- `payment_worker_service` → `POST /api/v1/partner` với `action = AUTHORIZE` / `CAPTURE`.
- `shipping_service` → `POST /api/v1/partner` với `action = CREATE`, lấy `trackingCode` trả về.

## Cấu trúc

```
partner_service/src/main/java/com/miniecommerce/partner/
├── controller/
│   ├── PartnerController.java              # 1 POST duy nhất
│   └── PartnerExceptionHandler.java
├── domain/
│   ├── PartnerAction.java                  # AUTHORIZE/CAPTURE/CREATE/TRACK/CANCEL
│   └── PartnerType.java
├── dto/
│   ├── PartnerRequest.java                 # order message dùng chung
│   ├── PartnerResult.java
│   └── PartnerCallback.java
├── service/
│   └── PartnerService.java                 # chọn strategy + callback async
└── strategy/
    ├── PartnerStrategy.java
    ├── PartnerContext.java
    ├── PartnerStrategyFactory.java
    ├── PaymentPartner.java
    ├── ShipperPartner.java
    ├── payment/VnPayPaymentPartner.java
    ├── payment/MomoPaymentPartner.java
    ├── shipping/GhnShipperPartner.java
    └── shipping/GhtkShipperPartner.java
```

## Cấu hình

`src/main/resources/application.yml`:

- `partner.default-payment` / `partner.default-shipper`
- `partner.callback-delay-ms`, `partner.retry-delay-ms`, `partner.delivery-interval-ms`
- `partner.shippers.ghn.*`, `partner.shippers.ghtk.*`

Payment worker chọn payment partner qua `PARTNER_PAYMENT_CODE` (mặc định `VNPAY`);
shipping service chọn shipping partner qua `PARTNER_SHIPPING_CODE` (mặc định `GHN`).
