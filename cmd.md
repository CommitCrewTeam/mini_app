# Command Notes

## Docker Compose

Chạy toàn bộ service trong `docker-compose.yml`:

```bash
docker compose up -d
```

Dừng và xoá container/network của compose:

```bash
docker compose down
```

Reset toàn bộ database và volume của project Compose:

Dừng các service Java đang chạy trong IDE trước. **Lệnh này xóa dữ liệu trong toàn bộ volume do Compose quản lý, bao gồm tất cả database PostgreSQL và lịch sử Liquibase.**

```bash
docker compose down --volumes --remove-orphans
docker compose up -d
```

## Reset database auth khi đổi schema UUID sang BIGINT

`docker compose down --remove-orphans` không xóa volume `postgres_data`, nên bảng và lịch sử Liquibase vẫn còn.

Dừng auth service trước. Lệnh sau **xóa toàn bộ bảng và dữ liệu trong schema public của database auth_service**, bao gồm lịch sử Liquibase; không reset database của service khác:

```powershell
docker compose exec -T postgres psql -v ON_ERROR_STOP=1 -U ecommerce_user -d auth_service -c "DROP SCHEMA public CASCADE; CREATE SCHEMA public AUTHORIZATION ecommerce_user;"
.\gradlew.bat :auth_service:classes
```

Sau đó chạy lại auth service để Liquibase tạo bảng BIGINT và seed lại. Không chỉ clear checksum vì thao tác đó không chuyển kiểu cột UUID sang BIGINT.

Kiểm tra service đang chạy:

```bash
docker compose ps
```

Xem log:

```bash
docker compose logs -f
```
```bash
taskkill //PID $(netstat -ano | grep ':6014' | grep LISTENING | awk '{print $5}' | head -1) //F
```
