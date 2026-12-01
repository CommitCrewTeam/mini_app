# Flow chuyển tiền: Transaction, Payment-order, Payment, Ledger, Account, Core

Tài liệu này giả định mô hình sau, cần đối chiếu lại với hệ thống thật:

- Mọi thay đổi tiền đi qua **ledger-service** (cửa duy nhất).
- **account-service** giữ balance.
- **Core banking** (T24, Thought Machine...) nằm sau ledger. Vai trò chính xác của core xem mục 6.

Tên service mỗi bank một kiểu. Điều cần chốt là ranh giới trách nhiệm.

## 1. Vai trò từng service

| Service | Nhiệm vụ | Giữ số dư? |
|---|---|---|
| **transaction-service** | Nhận yêu cầu, validate, hạn mức, phí, điều phối: hold, tạo lệnh, nhận kết quả, post hoặc release | Không |
| **payment-order** | Giữ lệnh thanh toán và state machine, trả "đã nhận" nhanh, là nguồn sự thật về trạng thái lệnh | Không |
| **payment (executor)** | Làm việc với đối tác: build message, gửi NAPAS/SWIFT, nhận phản hồi, retry, timeout, đối soát | Không |
| **ledger-service** | Cổng duy nhất thay đổi tiền: hold, post, release, reverse; giữ journal bút toán; idempotency | Không (điều phối) |
| **account-service** | Giữ balance (posted, held, available) | **Có** |
| **core banking** | Sổ kế toán GL, sản phẩm phức tạp (vay, tiết kiệm, lãi), EOD; có thể là nguồn sự thật cho tài khoản truyền thống | Tùy vai trò |

Nguyên tắc: ngoài ledger/account (và core nếu core giữ số dư), **không service nào được tự đổi số dư**. Transaction, payment-order, payment chỉ ra lệnh qua API có idempotency key.

## 2. Sequence chính: chuyển liên ngân hàng đi

Giả định: ledger điều phối account (account giữ balance), core nhận GL bất đồng bộ.

```mermaid
sequenceDiagram
    participant T as Transaction
    participant L as Ledger
    participant A as Account
    participant PO as Payment-order
    participant P as Payment (executor)
    participant N as NAPAS
    participant C as Core

    T->>L: hold tiền (idempotency_key)
    L->>A: hold (kiểm tra đủ tiền + giữ, atomic)
    A-->>L: OK
    L-->>T: ledger_hold_id
    T->>PO: tạo lệnh thanh toán
    PO-->>T: đã nhận (PENDING)
    PO->>P: queue hoặc quét DB
    P->>N: gửi message
    N-->>P: phản hồi
    P->>PO: kết quả
    PO->>T: event kết quả

    alt SUCCEEDED
        T->>L: post
        L->>A: debit khách, release hold
        L-->>T: ledger_txn_id
    else FAILED
        T->>L: release hold
        L->>A: release
        L-->>T: ledger_txn_id
    else UNKNOWN (timeout)
        Note over T,PO: Giữ nguyên hold, chờ đối soát hoặc tra soát
    end

    L-)C: bút toán tổng hợp GL (async, batch hoặc event)
```

Ba nhánh kết quả:

- **SUCCEEDED**: ledger post (nợ khách, có TK trung gian liên ngân hàng và phí), release hold.
- **FAILED**: ledger release hold.
- **UNKNOWN**: giữ hold, trạng thái treo, chờ đối soát rồi mới quyết định post hay release. Không tự reverse.

Chuyển nội bộ cùng bank không đi qua payment-order và payment: Transaction validate rồi gọi ledger ghi một bút toán nợ A, có B, có phí (atomic).

## 3. Sequence biến thể: core giữ số dư thật (sync)

Dùng khi tài khoản của khách do core giữ số dư (tài khoản thanh toán truyền thống). Ledger gọi core đồng bộ, core là nguồn sự thật.

```mermaid
sequenceDiagram
    participant T as Transaction
    participant L as Ledger
    participant C as Core

    T->>L: hold tiền (idempotency_key)
    L->>C: hold (core API, idempotency_key)
    alt Core trả lời
        C-->>L: core_hold_id
        L-->>T: ledger_hold_id
    else Core timeout
        Note over L,C: Coi là CHƯA RÕ, không phải thất bại
        L->>C: tra lại theo idempotency_key
        C-->>L: trạng thái thật
        L-->>T: kết quả hoặc PENDING
    end
```

Điểm cần canh khi gọi core đồng bộ:

- Timeout cứng và rõ ràng; timeout là **chưa rõ kết quả**.
- Idempotency key trên mọi lệnh gọi core, retry dùng đúng key.
- Sau timeout phải **tra lại** (theo key hoặc `core_ref`) trước khi retry hoặc release.
- Circuit breaker và giới hạn tải, vì core thường chậm và có giờ chốt (cutoff, EOD).

## 4. Sync hay async giữa ledger và core

| Thao tác | Thường là | Vì sao |
|---|---|---|
| Hold, post, release trên tài khoản core giữ số dư thật | **Sync** | Cần biết ngay đủ tiền hay không để trả lời khách |
| Đẩy bút toán tổng hợp (GL), báo cáo | **Async** (batch hoặc event) | Không cần realtime, khối lượng lớn, core có giờ chốt |
| Core báo ngược: phí, lãi, thay đổi số dư tự sinh | **Async** (event hoặc file) | Core tự phát sinh |
| Đối soát ledger với core | **Async** (batch) | So khớp cuối ngày |

Tóm lại: đường tiền realtime thì sync, đường kế toán và đối soát thì async.

## 5. DB từng service

Liên kết giữa các DB chỉ bằng id (`transaction_ref`, `ledger_hold_id`, `payment_order_id`, `core_ref`), **không FK cross-service**.

### transaction-service

| Bảng | Nội dung |
|---|---|
| `transaction` | id, transaction_ref, type, channel, source_account, dest_account/dest_bank, amount, fee, currency, status, idempotency_key, ledger_hold_id, ledger_txn_id, created_at, updated_at |
| `transaction_step` / `saga_instance` | Từng bước đã chạy, kết quả, lỗi, để retry và compensate |
| `limit_usage` | Hạn mức đã dùng trong ngày/tháng (không phải số dư) |
| `limit_rule`, `fee_rule` | Luật hạn mức, biểu phí |
| `outbox`, `inbox` | Gửi lệnh, nhận event, chống xử lý trùng |

### payment-order

| Bảng | Nội dung |
|---|---|
| `payment_order` | id, transaction_ref, idempotency_key UNIQUE, type, source_account, dest_bank, dest_account, dest_name, amount, fee, currency, status, route, failure_code, version, created_at, updated_at |
| `payment_order_history` | order_id, from_status, to_status, reason, created_at |
| `outbox`, `inbox` | Đẩy lệnh xuống executor, nhận kết quả |

Trạng thái: `CREATED -> SUBMITTED -> SENT -> SUCCEEDED | FAILED | UNKNOWN -> (RECONCILED)`

### payment (executor)

| Bảng | Nội dung |
|---|---|
| `payment_attempt` | id, payment_order_id, attempt_no, partner, status (SENT, ACKED, REJECTED, TIMEOUT), partner_ref, sent_at, responded_at |
| `partner_message` | id, attempt_id, direction (OUT/IN), message_type, raw_payload, created_at |
| `settlement_record`, `recon_item` | Dữ liệu đối soát, quyết toán |
| `partner_config` | Endpoint, cutoff, route |
| `outbox`, `inbox` | |

Executor chỉ ghi vào bảng của mình, **không UPDATE trực tiếp** `payment_order`; kết quả báo về qua payment-order.

### ledger-service (gợi ý)

| Bảng | Nội dung |
|---|---|
| `ledger_transaction` | Mỗi dòng = một chân bút toán: id, transaction_id, account_id, direction (DEBIT/CREDIT), amount, currency, balance_after, type (TRANSFER, FEE, HOLD, RELEASE, REVERSAL), idempotency_key, reference_id, created_at |
| `hold` (nếu hold quản lý ở ledger) | hold_id, account_id, amount, status, idempotency_key, expires_at |
| `core_mapping` (nếu gọi core) | ledger_txn_id/hold_id <-> core_ref/core_hold_id, trạng thái đồng bộ |
| `outbox`, `inbox` | Phát event, đẩy GL sang core |

Ràng buộc: `UNIQUE (idempotency_key, account_id)`; chỉ INSERT, sai thì ghi dòng đảo; mỗi `transaction_id` tổng DEBIT = tổng CREDIT.

### account-service (gợi ý)

| Bảng | Nội dung |
|---|---|
| `account` | id, code, owner, type, currency, status (master data, ít đổi) |
| `account_balance` | account_id PK, currency, balance, held_amount, version, last_ledger_entry_id, updated_at |

`account_balance` tách riêng khỏi `account` vì ghi liên tục (hot row), balance là dữ liệu dẫn xuất rebuild được từ ledger. Cập nhật an toàn: `UPDATE ... SET balance = balance - :amt, version = version + 1 WHERE account_id = :id AND balance - held_amount >= :amt`.

## 6. Core nằm ở đâu: 3 vai trò hay gặp

| Vai trò | Mô tả | Dấu hiệu nhận biết |
|---|---|---|
| **1. Core phía sau, nhận GL** | Hệ thống realtime là ledger/account, core chỉ nhận bút toán tổng hợp để lên sổ kế toán | Ledger có job đẩy GL cuối ngày, không gọi core trong luồng chuyển tiền |
| **2. Core là nguồn sự thật, account là bản sao** | Hold/post gọi core, account chỉ là bản chiếu để app đọc nhanh | Balance có cột `synced_at`/`core_balance`, có consumer event từ core, account không tự trừ balance |
| **3. Chia theo loại tài khoản** | Tài khoản truyền thống/khoản vay/tiết kiệm ở core, ví và tài khoản số ở account | Có trường `account_type` hoặc `source = CORE/INTERNAL` |

Mục 2 vẽ vai trò 1 (kèm GL async). Mục 3 vẽ vai trò 2/3 cho phần tài khoản do core giữ.

Câu hỏi quan trọng nhất để chốt mô hình: **"Số dư thật của một tài khoản khách nằm ở account hay ở core?"**

## 7. Quan hệ account và ledger (chưa chắc, cần kiểm chứng)

| Kiểu | Mô tả |
|---|---|
| **A. Ledger điều phối** | Ledger ghi journal rồi gọi account cập nhật balance; chỉ ledger được gọi account |
| **B. Ledger là nguồn sự thật** | Ledger ghi bút toán rồi phát event, account cập nhật balance sau (có độ trễ) |
| **C. Account quyết định** | Account check đủ tiền và trừ atomic, ledger ghi chứng từ sau |

Mục 2 vẽ kiểu A. Cách nhận biết: account có API debit/credit chỉ ledger gọi (A hoặc C), account chỉ có consumer Kafka (B), balance có `last_ledger_entry_id` (A hoặc B), có `UPDATE ... WHERE balance >= amount` (A hoặc C).

## 8. Câu hỏi cần hỏi team ledger/account

1. Nguồn sự thật của số dư là account, ledger hay core?
2. Ghi journal và cập nhật balance có atomic không (cùng DB transaction, hay outbox/saga)?
3. Hold nằm ở ledger hay account?
4. Ledger có gọi core trong luồng realtime không, hay core chỉ nhận GL sau?
5. Core timeout thì ledger trả trạng thái gì cho Transaction (thất bại hay treo)?
6. Idempotency key của lệnh gọi ledger là gì, retry có an toàn không?
7. Giờ chốt EOD/cutoff của core có ảnh hưởng value date của giao dịch không?
8. Lệch giữa các bên thì đối soát thế nào, ai sửa?

## 9. Lưu ý thiết kế cho phần Transaction, Payment-order, Payment

- **Chỉ gọi ledger** để hold, post, release, reverse. Không gọi thẳng account hay core để đổi số dư.
- Đọc số dư thì hỏi account (hoặc theo quy định của bank). Sau giao dịch, balance có thể trễ nếu account cập nhật không atomic với ledger.
- Lưu `ledger_hold_id`, `ledger_txn_id` (và `core_ref` nếu có) để đối soát.
- Gắn idempotency key vào mọi lệnh gọi ledger, mọi retry dùng lại đúng key.
- Mỗi lần ghi DB và phát message đi qua **outbox** trong cùng một DB transaction.
- Trạng thái treo (`UNKNOWN`) là chuyện bình thường, thiết kế sẵn.
- Có đối soát nội bộ (Transaction với Ledger), đối soát ledger với account và core, và đối soát cuối ngày với NAPAS/đối tác.
- Hệ thống nhỏ có thể gộp: một monolith module tách rõ, giữ hai bảng riêng cho order và attempt để tách dần.


## 10. Current implementation: separate ledger and account saga (2026-12-01)

`ledger_service` now runs on port **6016**, uses WebFlux/R2DBC, and owns its own
`ledger_service` PostgreSQL database. The account component remains inside
`auth_service` (6003), with its existing MVC/JPA/JDBC stack and database.
The ledger REST controller, journal entity/repository and direct balance writes
have been removed from auth. Transaction now calls `LEDGER_URL`, not `AUTH_URL`.

| Owner | Tables |
| --- | --- |
| ledger_service | ledger_transaction, ledger_hold, ledger_operation, ledger_inbox, ledger_outbox |
| Account in auth_service | account_balance, account_hold, account_inbox, account_outbox |

Account balances are authoritative in auth. Ledger holds describe saga progress;
account holds protect actual funds. Account IDs in the ledger DB have no foreign
keys to auth tables. Transfer journal rows remain append-only and are inserted as
an equal DEBIT/CREDIT pair in one ledger transaction.

```mermaid
sequenceDiagram
    participant T as Transaction
    participant L as Ledger service
    participant K as Kafka
    participant A as Account in auth
    T->>L: POST hold (orderId:hold)
    L->>L: TX: HOLD_PENDING + operation + outbox
    L-->>T: 202 / HOLD_PENDING
    L->>K: account.commands (HOLD)
    K->>A: AccountCommand
    A->>A: TX: inbox + account hold/balance + reply outbox
    A->>K: account.replies (success or rejection)
    K->>L: AccountReply
    L->>L: TX: inbox + HELD or REJECTED
    T->>L: Retry same idempotent hold request
    L-->>T: HELD
    Note over T: Start payment-order / executor only after HELD
    T->>L: POST post or release after payment result
    L->>L: TX: pending operation + outbox
    L->>K: account.commands (POST or RELEASE)
    K->>A: AccountCommand
    A->>A: TX: inbox + balances/hold + reply outbox
    A->>K: account.replies
    K->>L: AccountReply
    L->>L: TX: inbox + journal for POST + final state
    T->>L: Retry same request to observe completion
    L-->>T: POSTED or RELEASED
```

### Delivery, consistency and compensation

- Commands use `orderId:hold`, `orderId:post`, `orderId:release` as business keys.
  Stable message IDs are stored in outbox. Inbox deduplicates both transport IDs and
  operation keys, and rejects conflicting payloads. Duplicate messages do not
  debit/credit twice or insert another pair of journal entries.
- Each side commits inbox, business changes and its outgoing message in a local DB
  transaction. Kafka offsets are acknowledged only after commit. Ledger's Kafka
  consumer waits on its consumer thread; HTTP handlers and database work remain reactive.
- Outbox relays lock one row using `FOR UPDATE SKIP LOCKED`, await Kafka ACK, then mark
  it published. Failure backs off up to 300 seconds. A crash after Kafka ACK but
  before marking published replays the same message ID safely.
- Ledger locks the hold before accepting POST/RELEASE or applying account replies.
  Account locks the hold and both balance rows in account-ID order; posting and
  releasing the same hold cannot both win. The command and reply are correlated
  using hold ID, operation key, action and original command ID.
- Account rejection of HOLD results in REJECTED, and transaction becomes FAILED.
  Payment failure requests RELEASE as the saga compensation. Payment UNKNOWN keeps
  the hold. No timeout automatically releases funds.
- POST_REJECTED / RELEASE_REJECTED remain visible for operator investigation in
  `ledger_hold.failure_code`; transaction does not falsely complete or compensate a
  payment that already succeeded at the partner.
- If account has committed but ledger is unavailable, the durable reply is replayed;
  transaction remains pending until ledger writes the journal and final state.
  Consumer errors retry indefinitely instead of silently skipping a financial message.
  Malformed/conflicting messages require inspection and may block their partition.
- This is eventual consistency between two DBs, not a distributed SQL transaction.
  Broker ACLs must restrict command producers to ledger and account reply/opening
  event producers to auth. Do not discard inbox/outbox data or replay old Kafka data
  into only one freshly reset service DB.

### Account import

Account import no longer inserts into `ledger_transaction`. Its existing batch
transaction creates the account/balance and an `AccountBalanceOpened` outbox event.
Ledger consumes `account.balance-opened` through its inbox and writes the IMPORT
opening entry. Reimporting an existing balance does not emit another opening event.
Opening entries retain the earlier single-account IMPORT semantics; transfer
entries are paired. Zero opening balances do not create a journal entry.

### Local setup and API

1. Provision the new `ledger_service` database (included in Compose's postgres_init).
   Changelogs were edited/replaced directly according to `docs/promts/rule.txt`.
   Use matching fresh development schemas. Existing auth ledger rows are **not**
   automatically copied or deleted; this change performs no database reset or live
   data migration. Preserve/export old journal/hold data if needed before preparing
   an existing environment, and do not reset one side while commands are in flight.
2. The local topic manifest includes `account.commands`, `account.replies` and
   `account.balance-opened`. Apply it using the existing Kafka GitOps script.
3. Move `LEDGER_SETTLEMENT_ACCOUNT` from auth's process environment to ledger's.
   Source and settlement accounts/balance rows remain in auth, with matching currency.
   Order's current `customerId` is still assumed to be the source auth account UUID.
4. Set transaction's `LEDGER_URL=http://localhost:6016` and `LEDGER_SERVICE_TOKEN`.
   Ledger validates the existing auth HS256 JWT and requires permission `ledger.write`.
   The seeded `ROLE_TRANSACTION_SERVICE` and permission remain in auth. Use the same
   `JWT_SECRET` on auth and ledger. Token renewal remains manual in this scaffold.
5. Start ledger with `./gradlew.bat :ledger_service:bootRun` from the repository root.
   Start auth and the existing order/inventory/payment services as usual.
   Partner stub settings remain `PAYMENT_PARTNER_MODE=stub` and
   `PAYMENT_PARTNER_STUB_RESULT=SUCCEEDED`, FAILED or UNKNOWN on executor.

Ledger endpoints (all except health require `ledger.write`):

| Method | Path | Result |
| --- | --- | --- |
| POST | /internal/v1/ledger/holds | Accept or retrieve hold by orderId; Idempotency-Key: orderId:hold |
| POST | /internal/v1/ledger/holds/{id}/post | Accept post; Idempotency-Key: orderId:post |
| POST | /internal/v1/ledger/holds/{id}/release | Accept release; Idempotency-Key: orderId:release |
| GET | /internal/v1/ledger/holds/{id} | Read current state |

POST responses use HTTP 202, including idempotent retrieval of existing operations.
The JSON `status` determines completion. Transaction proceeds only on HELD, POSTED
or RELEASED as appropriate; a 202 alone never advances payment or marks it successful.

Order -> transaction -> payment-order -> executor remains the earlier durable
polling workflow, with one worker instance per service. Order confirmation,
reservation commit/release and fulfillment are still the next saga increment;
this extraction does not implement them. Read payment state using
`GET /api/v1/orders/{orderId}/payment`.

Validation: compileJava passes for common, ledger, auth and transaction. No new
unit/integration tests were written per rule.txt. Runtime Kafka/DB end-to-end
behavior has not been exercised in this change.
