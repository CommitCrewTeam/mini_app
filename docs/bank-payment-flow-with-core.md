> Current implementation: see **10. Current implementation: balances and ledger in auth** below.
> Earlier sequences describe the previous transaction-led flow or architectural alternatives.

# Flow chuyển tiền: Transaction, Payment-order, Payment, Ledger, Account, Core

Tài liệu này giả định mô hình sau, cần đối chiếu lại với hệ thống thật:

- Mọi thay đổi tiền đi qua **ledger-service** (cửa duy nhất).
- **account-service** giữ balance.
- **Core banking** (T24, Thought Machine...) nằm sau ledger. Vai trò chính xác của core xem mục 6.

Tên service mỗi bank một kiểu. Điều cần chốt là ranh giới trách nhiệm.

## 1. Vai trò từng service

| Service                 | Nhiệm vụ                                                                                                        | Giữ số dư?        |
|-------------------------|-----------------------------------------------------------------------------------------------------------------|-------------------|
| **transaction-service** | Nhận yêu cầu, validate, hạn mức, phí, điều phối: hold, tạo lệnh, nhận kết quả, post hoặc release                | Không             |
| **payment-order**       | Giữ lệnh thanh toán và state machine, trả "đã nhận" nhanh, là nguồn sự thật về trạng thái lệnh                  | Không             |
| **payment (worker)**    | Làm việc với đối tác: build message, gửi NAPAS/SWIFT, nhận phản hồi, retry, timeout, đối soát                   | Không             |
| **ledger-service**      | Cổng duy nhất thay đổi tiền: hold, post, release, reverse; giữ journal bút toán; idempotency                    | Không (điều phối) |
| **account-service**     | Giữ balance (posted, held, available)                                                                           | **Có**            |
| **core banking**        | Sổ kế toán GL, sản phẩm phức tạp (vay, tiết kiệm, lãi), EOD; có thể là nguồn sự thật cho tài khoản truyền thống | Tùy vai trò       |

Nguyên tắc: ngoài ledger/account (và core nếu core giữ số dư), **không service nào được tự đổi số dư**. Transaction,
payment-order, payment chỉ ra lệnh qua API có idempotency key.

## 2. Sequence chính: chuyển liên ngân hàng đi

Giả định: ledger điều phối account (account giữ balance), core nhận GL bất đồng bộ.

```mermaid
sequenceDiagram
    participant T as Transaction
    participant L as Ledger
    participant A as Account
    participant PO as Payment-order
    participant P as Payment (worker)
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

Chuyển nội bộ cùng bank không đi qua payment-order và payment: Transaction validate rồi gọi ledger ghi một bút toán nợ
A, có B, có phí (atomic).

## 3. Sequence biến thể: core giữ số dư thật (sync)

Dùng khi tài khoản của khách do core giữ số dư (tài khoản thanh toán truyền thống). Ledger gọi core đồng bộ, core là
nguồn sự thật.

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

| Thao tác                                               | Thường là                    | Vì sao                                               |
|--------------------------------------------------------|------------------------------|------------------------------------------------------|
| Hold, post, release trên tài khoản core giữ số dư thật | **Sync**                     | Cần biết ngay đủ tiền hay không để trả lời khách     |
| Đẩy bút toán tổng hợp (GL), báo cáo                    | **Async** (batch hoặc event) | Không cần realtime, khối lượng lớn, core có giờ chốt |
| Core báo ngược: phí, lãi, thay đổi số dư tự sinh       | **Async** (event hoặc file)  | Core tự phát sinh                                    |
| Đối soát ledger với core                               | **Async** (batch)            | So khớp cuối ngày                                    |

Tóm lại: đường tiền realtime thì sync, đường kế toán và đối soát thì async.

## 5. DB từng service

Liên kết giữa các DB chỉ bằng id (`transaction_ref`, `ledger_hold_id`, `payment_order_id`, `core_ref`), **không FK
cross-service**.

### transaction-service

| Bảng                                 | Nội dung                                                                                                                                                                          |
|--------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `transaction`                        | id, transaction_ref, type, channel, source_account, dest_account/dest_bank, amount, fee, currency, status, idempotency_key, ledger_hold_id, ledger_txn_id, created_at, updated_at |
| `transaction_step` / `saga_instance` | Từng bước đã chạy, kết quả, lỗi, để retry và compensate                                                                                                                           |
| `limit_usage`                        | Hạn mức đã dùng trong ngày/tháng (không phải số dư)                                                                                                                               |
| `limit_rule`, `fee_rule`             | Luật hạn mức, biểu phí                                                                                                                                                            |
| `outbox`, `inbox`                    | Gửi lệnh, nhận event, chống xử lý trùng                                                                                                                                           |

### payment-order

| Bảng                    | Nội dung                                                                                                                                                                                   |
|-------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `payment_order`         | id, transaction_ref, idempotency_key UNIQUE, type, source_account, dest_bank, dest_account, dest_name, amount, fee, currency, status, route, failure_code, version, created_at, updated_at |
| `payment_order_history` | order_id, from_status, to_status, reason, created_at                                                                                                                                       |
| `outbox`, `inbox`       | Đẩy lệnh xuống worker, nhận kết quả                                                                                                                                                        |

Trạng thái: `CREATED -> SUBMITTED -> SENT -> SUCCEEDED | FAILED | UNKNOWN -> (RECONCILED)`

### payment (worker)

| Bảng                              | Nội dung                                                                                                               |
|-----------------------------------|------------------------------------------------------------------------------------------------------------------------|
| `payment_attempt`                 | id, payment_order_id, attempt_no, partner, status (SENT, ACKED, REJECTED, TIMEOUT), partner_ref, sent_at, responded_at |
| `partner_message`                 | id, attempt_id, direction (OUT/IN), message_type, raw_payload, created_at                                              |
| `settlement_record`, `recon_item` | Dữ liệu đối soát, quyết toán                                                                                           |
| `partner_config`                  | Endpoint, cutoff, route                                                                                                |
| `outbox`, `inbox`                 |                                                                                                                        |

Worker chỉ ghi vào bảng của mình, **không UPDATE trực tiếp** `payment_order`; kết quả báo về qua payment-order.

### ledger-service (gợi ý)

| Bảng                               | Nội dung                                                                                                                                                                                                          |
|------------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `ledger_transaction`               | Mỗi dòng = một chân bút toán: id, transaction_id, account_id, direction (DEBIT/CREDIT), amount, currency, balance_after, type (TRANSFER, FEE, HOLD, RELEASE, REVERSAL), idempotency_key, reference_id, created_at |
| `hold` (nếu hold quản lý ở ledger) | hold_id, account_id, amount, status, idempotency_key, expires_at                                                                                                                                                  |
| `core_mapping` (nếu gọi core)      | ledger_txn_id/hold_id <-> core_ref/core_hold_id, trạng thái đồng bộ                                                                                                                                               |
| `outbox`, `inbox`                  | Phát event, đẩy GL sang core                                                                                                                                                                                      |

Ràng buộc: `UNIQUE (idempotency_key, account_id)`; chỉ INSERT, sai thì ghi dòng đảo; mỗi `transaction_id` tổng DEBIT =
tổng CREDIT.

### account-service (gợi ý)

| Bảng              | Nội dung                                                                                 |
|-------------------|------------------------------------------------------------------------------------------|
| `account`         | id, code, owner, type, currency, status (master data, ít đổi)                            |
| `account_balance` | account_id PK, currency, balance, held_amount, version, last_ledger_entry_id, updated_at |

`account_balance` tách riêng khỏi `account` vì ghi liên tục (hot row), balance là dữ liệu dẫn xuất rebuild được từ
ledger. Cập nhật an toàn:
`UPDATE ... SET balance = balance - :amt, version = version + 1 WHERE account_id = :id AND balance - held_amount >= :amt`.

## 6. Core nằm ở đâu: 3 vai trò hay gặp

| Vai trò                                          | Mô tả                                                                                  | Dấu hiệu nhận biết                                                                                 |
|--------------------------------------------------|----------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------|
| **1. Core phía sau, nhận GL**                    | Hệ thống realtime là ledger/account, core chỉ nhận bút toán tổng hợp để lên sổ kế toán | Ledger có job đẩy GL cuối ngày, không gọi core trong luồng chuyển tiền                             |
| **2. Core là nguồn sự thật, account là bản sao** | Hold/post gọi core, account chỉ là bản chiếu để app đọc nhanh                          | Balance có cột `synced_at`/`core_balance`, có consumer event từ core, account không tự trừ balance |
| **3. Chia theo loại tài khoản**                  | Tài khoản truyền thống/khoản vay/tiết kiệm ở core, ví và tài khoản số ở account        | Có trường `account_type` hoặc `source = CORE/INTERNAL`                                             |

Mục 2 vẽ vai trò 1 (kèm GL async). Mục 3 vẽ vai trò 2/3 cho phần tài khoản do core giữ.

Câu hỏi quan trọng nhất để chốt mô hình: **"Số dư thật của một tài khoản khách nằm ở account hay ở core?"**

## 7. Quan hệ account và ledger (chưa chắc, cần kiểm chứng)

| Kiểu                           | Mô tả                                                                            |
|--------------------------------|----------------------------------------------------------------------------------|
| **A. Ledger điều phối**        | Ledger ghi journal rồi gọi account cập nhật balance; chỉ ledger được gọi account |
| **B. Ledger là nguồn sự thật** | Ledger ghi bút toán rồi phát event, account cập nhật balance sau (có độ trễ)     |
| **C. Account quyết định**      | Account check đủ tiền và trừ atomic, ledger ghi chứng từ sau                     |

Mục 2 vẽ kiểu A. Cách nhận biết: account có API debit/credit chỉ ledger gọi (A hoặc C), account chỉ có consumer Kafka (
B), balance có `last_ledger_entry_id` (A hoặc B), có `UPDATE ... WHERE balance >= amount` (A hoặc C).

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
- Đọc số dư thì hỏi account (hoặc theo quy định của bank). Sau giao dịch, balance có thể trễ nếu account cập nhật không
  atomic với ledger.
- Lưu `ledger_hold_id`, `ledger_txn_id` (và `core_ref` nếu có) để đối soát.
- Gắn idempotency key vào mọi lệnh gọi ledger, mọi retry dùng lại đúng key.
- Mỗi lần ghi DB và phát message đi qua **outbox** trong cùng một DB transaction.
- Trạng thái treo (`UNKNOWN`) là chuyện bình thường, thiết kế sẵn.
- Có đối soát nội bộ (Transaction với Ledger), đối soát ledger với account và core, và đối soát cuối ngày với NAPAS/đối
  tác.
- Hệ thống nhỏ có thể gộp: một monolith module tách rõ, giữ hai bảng riêng cho order và attempt để tách dần.

## 10. Current implementation: balances and ledger in auth

Sections 1-9 above describe the earlier conceptual design. The running service flow is now:

```mermaid
sequenceDiagram
    participant O as order_service
    participant P as payment_order_service
    participant T as transaction_service
    participant A as auth_service
    participant E as payment_worker_service
    participant B as Partner
    O->>P: Submit payment / poll
    P->>T: Create transaction / poll
    T->>A: HTTP HOLD
    A->>A: Lock hold and balances; increase held_amount; commit
    A-->>T: HOLD result
    T-->>P: HELD
    P->>E: Execute / poll
    E->>B: Pay / query result
    B-->>E: Result
    E-->>P: SUCCEEDED / FAILED / UNKNOWN
    alt Partner success
        P->>T: POST
        T->>A: HTTP POST
        A->>A: One DB transaction: lock, debit/credit balances, insert journal pair, commit
        A-->>T: Success + ledgerTxnId
        T-->>P: SUCCEEDED
    else Partner failure
        P->>T: RELEASE
        T->>A: HTTP RELEASE
        A->>A: Lock, reduce held_amount, commit
        A-->>T: Success
        T-->>P: FAILED
    else Unknown result
        Note over P,A: Keep held funds while worker queries partner
    end
    P-->>O: Payment status
```

### Storage and transaction boundary

The separate ledger module, HTTP route and database provisioning have been removed.
Auth owns `account_balance`, `ledger_hold`, `ledger_operation`, `ledger_transaction`
and `account_inbox` in the same PostgreSQL database. `account_hold` is not used.
Ledger inbox/outbox and account outbox are unnecessary for this synchronous path;
`account_inbox` stores the command fingerprint and committed response for retries.

`AccountBalanceService.executeBalanceCommand` runs under Spring `@Transactional`:

1. Deduplicate by message ID and operation key; return the original response on retry.
2. Lock the matching `ledger_hold` with `SELECT ... FOR UPDATE` and check its payload/state.
3. Lock source and settlement rows in `account_balance` with `ORDER BY account_id FOR UPDATE`.
4. HOLD changes only reserved funds. RELEASE frees them without changing booked balance.
5. POST reduces source balance/reserved funds, increases settlement balance, and inserts
   equal DEBIT/CREDIT rows under one journal transaction ID.
6. Store the operation, final hold state and retry response, then commit before returning HTTP.

Journal writes require the caller's transaction (`Propagation.MANDATORY`). Any DB or
journal failure rolls back all balance, journal, hold and idempotency changes together.
The hold lock prevents simultaneous POST and RELEASE from both winning. Account locks
serialize concurrent payments against available funds. Retry after a lost HTTP response
returns the same journal ID without debiting or inserting journal rows twice.

Opening balance import now writes its existing single-account IMPORT journal entry in
the batch chunk transaction alongside the new balance. Only payment transfers use the
paired DEBIT/CREDIT posting; opening import semantics are unchanged. No Kafka event is
needed for either balance import or payment settlement.

### HTTP and configuration

All money commands go directly from transaction to auth synchronously. The outer
order/payment orchestration still uses durable workers and polling.

| Method | Auth path                                | Body                               |
|--------|------------------------------------------|------------------------------------|
| POST   | /internal/v1/accounts/holds              | AccountCommand with action HOLD    |
| POST   | /internal/v1/accounts/holds/{id}/post    | AccountCommand with action POST    |
| POST   | /internal/v1/accounts/holds/{id}/release | AccountCommand with action RELEASE |

Use `Idempotency-Key: orderId:hold`, `orderId:post` or `orderId:release`.
These internal demo endpoints do not require JWT or PreAuthorize. A committed result
returns HTTP 200 with `AccountReply`; business rejection has `succeeded=false` and a
failure code. POST success includes `ledgerTxnId`. Transaction retains POST/RELEASE
pending on rejection for investigation instead of treating a paid partner result as failed.

Transaction needs `AUTH_URL` (default `http://localhost:6003`) and
`TRANSACTION_SETTLEMENT_ACCOUNT`. The settlement account is stored with the transaction
so configuration changes cannot redirect an existing payment. No ledger URL/token,
separate ledger process, or account command/reply Kafka topics are needed.

Per `docs/promts/rule.txt`, the existing auth Liquibase script was edited directly.
Use a development schema matching that script. This code change does not migrate data
from an existing ledger database, reset databases, or alter running database schemas.
Order confirmation, stock commit/release and fulfillment remain separate work.
