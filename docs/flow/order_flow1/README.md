# Chạy order_flow1 bằng Git Bash

Thư mục này chứa tài liệu của nhánh `order_flow1`:

- **[Place Order — Full Flow (source of truth, 2026-12-07)](place-order-full-flow.md)** — sync/async, buffer, ordering,
  idempotency, state machines
- [Sequence PlantUML](order-sequence.puml)
- [Flow tổng quan (một phần đã lỗi thời)](order-flow.md)
- [Flow và breakpoint debug (một phần đã lỗi thời)](order-flow-debug.md)
- [Script chạy backend](run.sh)

## Chạy nhanh

Cần JDK 21 trên PATH, Docker Desktop đang chạy, Git Bash và mạng để Gradle/Docker tải dependency lần đầu. Chạy từ thư
mục gốc repo:

```bash
bash docs/flow/order_flow1/run.sh --dry-run
bash docs/flow/order_flow1/run.sh
```

Script kiểm tra nhánh hiện tại, kiểm tra port trống, build `bootJar`, bật PostgreSQL/Redis/Kafka bằng Docker Compose,
tạo database còn thiếu rồi chạy các JVM theo thứ tự phụ thuộc. Không xóa database hoặc dữ liệu có sẵn. Có thể gọi script
bằng đường dẫn tuyệt đối từ thư mục khác. Mỗi service chạy trực tiếp từ JAR; không cần mở nhiều terminal hoặc nhiều
Gradle daemon.

Giữ terminal mở. Nhấn **Ctrl+C** để dừng các JVM do lần chạy này mở. Docker vẫn chạy và dữ liệu được giữ lại. Nếu cần
dừng cả hạ tầng dùng chung, chạy riêng từ gốc repo:

```bash
docker compose stop postgres redis kafka
```

## Chạy lại và đọc log

```bash
# Dùng JAR đã build; bỏ cờ này sau khi sửa code Java/config.
bash docs/flow/order_flow1/run.sh --skip-build

# Hạ tầng và database từng service đã có sẵn ngoài Docker Compose.
bash docs/flow/order_flow1/run.sh --skip-build --skip-infra

# Xem log từ terminal Git Bash khác.
tail -f build/order_flow1/logs/order_service.log
tail -f build/order_flow1/logs/payment_order_service.log
```

Log nằm trong `build/order_flow1/logs`, được ghi lại mỗi lần chạy và không đưa vào Git. Nếu service lỗi/timeout, script
dừng các JVM đã mở và giữ log để kiểm tra. Mặc định chờ mỗi bước tối đa 180 giây; tăng bằng
`FLOW_START_TIMEOUT=300 bash docs/flow/order_flow1/run.sh`.

Script chỉ cho chạy trên nhánh `order_flow1`; dùng `--allow-branch` khi chủ động muốn chạy cùng bộ service trên nhánh
khác. Script không checkout nhánh. Nếu đóng terminal cưỡng bức, kiểm tra/dừng các JVM cũ trước khi xóa thư mục khóa rỗng
bằng `rmdir build/order_flow1/runner.lock`.

## Service và port mặc định

| Service                | Port | Vai trò                                         |
|------------------------|------|-------------------------------------------------|
| config_service         | 6001 | Cấu hình cho inventory và notification          |
| auth_service           | 6003 | Tài khoản, HOLD/POST/RELEASE                    |
| inventory_service      | 6004 | Giữ tồn kho                                     |
| shipping_service       | 6007 | Phương thức vận chuyển khi preview              |
| transaction_service    | 6014 | Điều phối giao dịch tiền                        |
| payment_worker_service | 6015 | Thực thi thanh toán                             |
| payment_order_service  | 6006 | Điều phối payment order                         |
| notification_service   | 6012 | Consume order.order_placed.command.notification |
| order_service          | 6005 | Tạo order và theo dõi payment                   |
| api_gateway            | 6002 | Điểm vào API                                    |

Hạ tầng: PostgreSQL `5432`, Redis `6379`, Kafka `9092`. Script dùng cấu hình localhost/port mặc định của repo; không đặt
các biến dùng chung như `SERVER_PORT`, `R2DBC_URL`, `JDBC_URL` cho tất cả JVM. Frontend, seed_service và Kafka UI không
tự chạy.

## Dữ liệu để thử thanh toán

Tất cả tài khoản mặc định được tạo tại một chỗ:
`auth_service/src/main/resources/db/changelog/changes/009-create-account-balance.yaml`. Không còn Java initializer tạo
superadmin.

- `superadmin`: mật khẩu mặc định cho DB mới là `strongpass`, quyền `ROLE_SUPER_ADMIN`, số dư khởi tạo `0 VND`. DB cũ
  giữ nguyên UUID, mật khẩu và số dư.
- `order_settlement`: tài khoản hệ thống nhận tiền như bên dưới.

Liquibase của auth_service tạo sẵn tài khoản hệ thống nhận tiền:

- Username: `order_settlement`
- Account ID: `1`
- Currency: `VND`; số dư ban đầu `0`, held amount `0`.
- Không đăng nhập, không có quyền admin; dùng để nhận tiền từ đơn hàng.

Transaction service và script mặc định dùng UUID này, không cần export biến. Seed nằm trong file hiện có
`009-create-account-balance.yaml`, có changeset riêng để chạy được cả trên DB đã tạo bảng; không reset số dư khi chạy
lại.

Chạy Auth trước Transaction khi dùng IntelliJ để Liquibase tạo tài khoản nhận. Sau khi lấy thay đổi, restart Auth rồi
restart Transaction. Các đơn PENDING sẽ được polling lại. Vẫn cần tài khoản mua có số dư và sản phẩm có tồn kho; seed
này không nạp tiền cho tài khoản mua.

Muốn dùng tài khoản nhận khác, đặt `TRANSACTION_SETTLEMENT_ACCOUNT` bằng UUID tài khoản có số dư VND trong Auth và khác
người mua. Với IntelliJ, đặt tại Run Configuration → Environment variables. Xóa biến cũ nếu đang để giá trị trống hoặc
placeholder để dùng mặc định.

Worker dùng `SkippedPaymentPartnerAdapter` trả `SUCCEEDED` ngay, tạm bỏ qua gọi partner bên ngoài. Database vẫn là
`payment_worker_service` để giữ dữ liệu idempotency hiện có. URL client dùng `PAYMENT_WORKER_URL`, gateway dùng
`PAYMENT_WORKER_SERVICE_URL`. Các điểm thiếu của flow (order chưa confirm/cancel, chưa trả tồn kho khi payment lỗi) được
đánh dấu trong sequence; script không thay đổi nghiệp vụ.

# Stock và payment: current flow

`order_service.POST /api/v1/orders -> LOCAL TX (orders + items + order.order_placed.command.notification outbox) -> HTTP POST inventory_service /internal/v1/stock-reservations (timeout 5s) -> RESERVED: LOCAL TX (AWAITING_PAYMENT -> order.create_payment.command.payment_order outbox -> PAYMENT_PROCESSING) | REJECTED: CANCELLED | HTTP lỗi: 502, order PENDING`.

Không còn `inventory.reserve_stock.command` / `inventory.reserve_stock.reply`. Inventory giữ kho trong một transaction
R2DBC và trả `{status}` ngay trong HTTP response; order_service không giữ DB transaction trong lúc gọi HTTP.
`order.order_placed.command.notification` vẫn là outbox async cho notification.

`order_outbox -> order.create_payment.command.payment_order -> CreatePaymentCommandListener -> inbox + payment_order + payment_order_outbox (one DB transaction) -> payment_order.execute_order.command.payment_worker (3 partition)`.

Payment-order no longer runs `PaymentOrderPollingJob` or the HTTP workflow that called transaction/worker services. Its
only scheduled publisher is `PaymentOrderOutboxPublishingJob`; it reads the outbox, not unfinished payment orders.
Worker consumes `payment_order.execute_order.command.payment_worker` with **3 concurrent consumers** (one per partition,
key=orderId), persists the saga, then its polling job drives HOLD -> partner -> POST/RELEASE. Every saga transition and
its versioned `PaymentStatusChanged` outbox event commit together; the reply relay publishes
`payment_worker.execute_order.reply.payment_order` (3 partition). Payment-order consumes replies and commits inbox + its
own API state together. `paymentOrderId` is the Kafka key; `sagaVersion` rejects stale replies. API state is PENDING ->
PROCESSING -> UNKNOWN -> SUCCEEDED/FAILED (steps can be skipped); UNKNOWN never regresses to PROCESSING, and terminal
states never change. `sagaState` exposes detailed progress such as HOLD_DONE and POST_PENDING separately. Worker owns a
command inbox, saga version/CAS, reply outbox, and durable next_check_at (30 seconds for SENT/UNKNOWN, 5 seconds after
execution errors). The outbox relay blocks later versions of a payment while an earlier version is pending. External
partner calls remain bypassed locally. Transaction-service now executes HOLD/POST/RELEASE in the request and returns
HTTP 200 with the persisted result; there is no transaction processing job. On timeout, the worker retries the same
command with its stable operation key. Older saga diagrams below describe the previous workflow, not the current
executable path.
