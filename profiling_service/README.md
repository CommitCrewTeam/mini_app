# PostgreSQL profiling service

Python CLI, mỗi worker dùng một connection riêng. Các case nằm trong `src/case/`.
Mặc định kết nối DB **auth_service** tại **127.0.0.1:5432**, cùng DB mà account sử dụng.
Dùng PostgreSQL trong `docker-compose.yml` ở gốc repository, container `mini_ecommerce_postgres`.
Không có container DB riêng cho profiling. Giới hạn tài nguyên và restart policy lấy từ Compose gốc.

## Chạy trên PowerShell

```powershell
cd profiling_service
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
docker compose -f ../docker-compose.yml up -d postgres
.\.venv\Scripts\python.exe -m src.main --help
```

Case tranh row lock: UPDATE một row rồi giữ transaction bằng `pg_sleep` trước COMMIT.
Tạo bảng `profiling.row_lock` trong DB `auth_service`; giá trị được cộng dồn qua các lần test.
Case này chưa cập nhật trực tiếp bảng `account_balance`.

```powershell
.\.venv\Scripts\python.exe -m src.main row_lock --concurrency 1 2 4 8 --hold-seconds 1
```

Case tạo áp lực RAM: sort chuỗi sinh từ `generate_series`, không tạo bảng dữ liệu lớn.
Mỗi session đặt `work_mem` riêng. PostgreSQL có thể spill ra disk hoặc hủy query;
không bảo đảm tải này sẽ làm container bị OOM kill.

```powershell
.\.venv\Scripts\python.exe -m src.main memory_sort --rows 500000 --work-mem-mb 128 --concurrency 1 2 4 8 --duration-seconds 15
```

Mở terminal khác, cũng tại thư mục này:

```powershell
docker stats mini_ecommerce_postgres
docker compose -f ../docker-compose.yml logs --tail 100 postgres
docker inspect mini_ecommerce_postgres --format '{{.State.Status}} OOMKilled={{.State.OOMKilled}} ExitCode={{.State.ExitCode}}'
```

Mất kết nối chưa chứng minh container bị OOM kill: kiểm tra `OOMKilled`, log PostgreSQL
và trạng thái container. Một backend bị kill có thể khiến PostgreSQL phục hồi trong
container còn sống. Exit code 137 riêng lẻ cũng chưa chứng minh OOM.

Output của CLI là JSON lines: bắt đầu/kết thúc stage, số query thành công/lỗi,
throughput và thời gian trung bình mỗi attempt (bao gồm chờ lock).
Runner dừng tạo query mới khi gặp lỗi, không tự retry.
`--duration-seconds` là cửa sổ tạo query; query đang chạy có thể kéo dài đến
`--query-timeout-seconds`. Ctrl+C cũng chờ các query đang chạy kết thúc/timeout.

Dùng `PROFILING_DSN` hoặc `--dsn` để ghi đè cấu hình kết nối; không in DSN ra log.
Chạy lại DB đã dừng bằng `docker compose -f ../docker-compose.yml start postgres`.
