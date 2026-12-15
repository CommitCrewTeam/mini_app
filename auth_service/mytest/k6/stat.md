# Chạy và đọc kết quả hot-row test

Test dùng `hot-row-adjustment.js` gọi `POST /internal/v1/accounts/adjustments`, cho nhiều VU cập nhật cùng dòng `account_balance` của tài khoản `2`. File `stat.sql` dùng để quan sát PostgreSQL trong lúc test.

**Trạng thái:** chưa chạy test trong lần tạo tài liệu này; các số bên dưới là kỳ vọng theo cấu hình, không phải kết quả đo thực tế.

## 1. Chuẩn bị

- Chạy các lệnh PowerShell từ thư mục gốc repository.
- PostgreSQL phải hoạt động ở `localhost:5432`, database `auth_service`, user `ecommerce_user`; nhập mật khẩu khi `psql` yêu cầu.
- Cần Java phù hợp với project, k6 và PostgreSQL client (`psql`) trong PATH. Có thể dùng Docker Desktop thay k6 cài local.
- Tài khoản `2` phải có dòng trong `account_balance`. Test mặc định CREDIT `1 VND` mỗi request thành công, làm tăng số dư và version thực tế trong database test.

## 2. Lệnh chạy

### Terminal 1: khởi động auth_service

```powershell
$env:ADJUSTMENT_LOCK_HOLD_SECONDS = '1'
.\gradlew.bat :auth_service:bootRun
```

Service dùng cổng `6003`. Cấu hình trên giữ transaction mở thêm 1 giây sau khi xử lý adjustment để dễ quan sát lock. Nếu service đã chạy, khởi động lại với biến môi trường này để áp dụng cấu hình.

### Terminal 2: kiểm tra database và theo dõi lock

Kiểm tra dòng được test trước khi chạy k6:

```powershell
psql -h localhost -p 5432 -U ecommerce_user -d auth_service -c "SELECT account_id, balance, held_amount, version, updated_at FROM account_balance WHERE account_id = 2;"
```

Chụp toàn bộ thống kê một lần và lưu file:

```powershell
psql -h localhost -p 5432 -U ecommerce_user -d auth_service -v ON_ERROR_STOP=1 -P pager=off -f auth_service/mytest/k6/stat.sql | Tee-Object -FilePath auth_service/mytest/k6/stat-output.txt
```

Để lấy mẫu liên tục trong khi k6 chạy, dùng lệnh sau; nhấn `Ctrl+C` để dừng. Cấu hình xác thực local qua `pgpass.conf` nếu muốn tránh nhập mật khẩu ở mỗi lượt kết nối.

```powershell
while ($true) {
    Get-Date -Format o | Tee-Object -FilePath auth_service/mytest/k6/stat-watch.txt -Append
    psql -h localhost -p 5432 -U ecommerce_user -d auth_service -v ON_ERROR_STOP=1 -P pager=off -f auth_service/mytest/k6/stat.sql | Tee-Object -FilePath auth_service/mytest/k6/stat-watch.txt -Append
    Start-Sleep -Seconds 1
}
```

Lưu ý: `psql -f ...` chạy xong rồi thoát. Trong phiên psql tương tác, `\watch 1` chỉ lặp lại câu truy vấn trong query buffer, không lặp cả 7 truy vấn của file; vòng lặp trên chạy lại toàn bộ file.

### Terminal 3: chạy k6 với 10 VU trong 30 giây

```powershell
k6 run -e BASE_URL=http://localhost:6003 -e ACCOUNT_ID=2 -e DIRECTION=CREDIT -e AMOUNT=1 -e VUS=10 -e DURATION=30s --summary-export=auth_service/mytest/k6/k6-summary.json auth_service/mytest/k6/hot-row-adjustment.js 2>&1 | Tee-Object -FilePath auth_service/mytest/k6/k6-output.txt
```

Nếu dùng Docker Desktop thay k6 local:

```powershell
docker run --rm --mount "type=bind,source=$($PWD.Path)/auth_service/mytest/k6,target=/scripts" grafana/k6 run -e BASE_URL=http://host.docker.internal:6003 -e ACCOUNT_ID=2 -e DIRECTION=CREDIT -e AMOUNT=1 -e VUS=10 -e DURATION=30s --summary-export=/scripts/k6-summary.json /scripts/hot-row-adjustment.js 2>&1 | Tee-Object -FilePath auth_service/mytest/k6/k6-output.txt
```

Sau khi k6 hoàn tất, chạy lại câu SELECT ở Terminal 2 để đối chiếu số dư và version. Đợi các request đang xử lý kết thúc trước khi chốt số liệu.

## 3. Tổng hợp kết quả kỳ vọng

Với `VUS=10`, cùng `ACCOUNT_ID=2`, giữ lock `1s`, đủ connection và không có tải khác:

| Chỉ số | Kỳ vọng / cách diễn giải |
| --- | --- |
| `root_blockers` | Thường là `1` khi đang tranh chấp: transaction giữ lock gốc. |
| `waiting` trong Summary | Có thể gần `9` khi cả 10 request đã vào database; dao động theo thời điểm lấy mẫu. |
| `active` | Có thể gần `10`; session đợi lock vẫn có thể mang state `active`. |
| `client_sessions` | Có thể lớn hơn số VU do connection pool và các client khác. |
| `holder_query` | Có thể thấy truy vấn `pg_sleep` của transaction đang giữ lock. |
| `wait_event_type` | `Lock` ở các session đang chờ. |
| `locktype` / `granted` | Có thể thấy `transactionid` hoặc `tuple` với `granted=false` ở phía chờ. |
| Throughput | Xấp xỉ tối đa `1 request/giây` cho cùng dòng khi mỗi transaction giữ lock ít nhất 1 giây; overhead có thể làm thấp hơn. |
| Latency | Khi hàng đợi ổn định, nhiều request có thể mất khoảng 10 giây với 10 VU; p95 thực tế phải lấy từ k6. |
| `http_req_failed` | Mong đợi `0%`; threshold hiện có yêu cầu `<1%`. |
| Checks | Cần kiểm tra cả `status 200` và `succeeded`; script chưa đặt threshold cho checks nên k6 có thể pass dù business check thất bại. |
| `balance`, `version` | Với CREDIT 1, mỗi cập nhật thành công tăng balance 1 và version 1; đối chiếu khi không có nguồn cập nhật khác. |

Các truy vấn Summary và waiter trong `stat.sql` lấy session của toàn database, không chỉ endpoint này. Tải khác có thể làm số liệu lệch khỏi kỳ vọng. Truy vấn số 5 cố định `account_id = 2`; nếu đổi `ACCOUNT_ID`, cần đổi điều kiện này khi quan sát.

Truy vấn số 2 đếm các blocker trực tiếp do `pg_blocking_pids()` trả về rồi loại blocker đang chờ. Nó không duyệt đệ quy toàn bộ chuỗi chặn, vì vậy cột `waiting` ở đây không bảo đảm bằng tổng waiter trong Summary. `RowExclusiveLock` là lock cấp bảng, không đủ để kết luận session giữ lock của dòng tài khoản `2`; cần đối chiếu query và blocker. Một số tuple lock có thể hiện trong `pg_locks`, nhưng view này không liệt kê đầy đủ mọi row lock.

Tăng VU lên `50` không tự động làm PostgreSQL vượt `max_connections`: pool giới hạn số connection mà ứng dụng mở. Request có thể chờ lấy connection, chờ row lock hoặc timeout; cần xem cấu hình pool và log để xác định nguyên nhân.

## 4. Bảng ghi nhận sau mỗi lần chạy

| Nội dung | Kết quả thực tế |
| --- | --- |
| Thời điểm / VUS / DURATION / lock-hold-seconds | Chưa đo |
| Số request / throughput | Chưa đo — xem `k6-output.txt` hoặc `k6-summary.json` |
| Latency avg / p95 / max | Chưa đo |
| `http_req_failed` / checks thất bại | Chưa đo |
| `root_blockers` / `waiting` trong lúc tải ổn định | Chưa đo — xem `stat-watch.txt` |
| Balance và version trước / sau | Chưa đo |
| Kết luận: lock contention / chờ pool / lỗi khác | Chưa có dữ liệu để kết luận |

Muốn đo khi bỏ độ trễ profiling, đặt `$env:ADJUSTMENT_LOCK_HOLD_SECONDS = '0'`, khởi động lại auth_service rồi chạy lại cùng cấu hình k6. Lưu kết quả từng lần ở tên file riêng để tránh ghi đè.
