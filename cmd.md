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

## Dừng tất cả service Java đang chạy

Các service Java lắng nghe trên port `6001`–`6016` (config 6001, gateway 6002, auth 6003, inventory 6004, order 6005, payment_order 6006, shipping 6007, product 6008, user 6009, plan 6010, pricing 6011, notification 6012, analytics 6013, transaction 6014, payment_worker 6015, partner 6016). Script dưới quét `netstat` và kill mọi process đang `LISTENING` trên các port này, không đụng tới PostgreSQL/Redis/Kafka của Docker:

```bash
for port in $(seq 6001 6016); do
  for pid in $(netstat -ano | tr -d '\r' | grep -E ":$port[[:space:]]" | grep LISTENING | awk '{print $5}' | sort -u); do
    [ -n "$pid" ] || continue
    echo "Killing PID $pid on port $port"
    taskkill //PID "$pid" //F
  done
done
```
