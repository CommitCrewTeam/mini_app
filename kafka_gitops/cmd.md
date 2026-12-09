# Chạy Kafka GitOps

Bật Docker Desktop, mở Git Bash tại thư mục `kafka_gitops`, rồi chạy:

```bash
bash apply_local.sh
```

# Xoá dữ liệu Kafka

Các lệnh dưới đây chạy từ thư mục gốc project (nơi có `docker-compose.yml`).

`MSYS_NO_PATHCONV=1` để Git Bash không đổi đường dẫn `/opt/kafka/...` thành đường dẫn Windows.

## 1. Xoá toàn bộ topic (giữ container Kafka)

```bash
cd /d/APP/commit_apps/mini_app

MSYS_NO_PATHCONV=1 docker compose exec -T kafka \
  /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:29092 --list \
  | grep -v '^__' \
  | while read -r topic; do
      MSYS_NO_PATHCONV=1 docker compose exec -T kafka \
        /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:29092 \
        --delete --topic "$topic"
    done

# Tạo lại topic theo topics.local.yaml
bash kafka_gitops/apply_local.sh
```

Lệnh này xoá message và topic, nhưng giữ consumer group và offset cũ. Offset cũ không ảnh hưởng topic mới.

## 2. Xoá một topic cụ thể

```bash
cd /d/APP/commit_apps/mini_app

MSYS_NO_PATHCONV=1 docker compose exec -T kafka \
  /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:29092 \
  --delete --topic order.order_placed.command.notification

bash kafka_gitops/apply_local.sh
```

## 2b. Xoá toàn bộ message của một topic (giữ topic, topic khác để nguyên)

Lệnh này xoá message đang có trong topic. Topic vẫn còn, các topic khác không đổi. Message gửi sau khi chạy lệnh vẫn được giữ.

```bash
cd /d/APP/commit_apps/mini_app

# Đổi tên topic cần xoá message
TOPIC=payment_order.execute_order.command.payment_worker

MSYS_NO_PATHCONV=1 docker compose exec -T kafka sh -c "
  /opt/kafka/bin/kafka-get-offsets.sh --bootstrap-server kafka:29092 --topic '$TOPIC' --time -1 \
    | awk -F: '{printf \"{\\\"topic\\\":\\\"%s\\\",\\\"partition\\\":%s,\\\"offset\\\":%s},\", \$1, \$2, \$3}' \
    | sed 's/,\$//' \
    | awk '{print \"{\\\"version\\\":1,\\\"partitions\\\":[\" \$0 \"]}\"}' \
    > /tmp/delete-topic-messages.json
  cat /tmp/delete-topic-messages.json
  /opt/kafka/bin/kafka-delete-records.sh --bootstrap-server kafka:29092 \
    --offset-json-file /tmp/delete-topic-messages.json
"
```

Kiểm tra lại message còn lại:

```bash
MSYS_NO_PATHCONV=1 docker compose exec -T kafka \
  /opt/kafka/bin/kafka-run-class.sh kafka.tools.GetOffsetShell \
  --bootstrap-server kafka:29092 --topic "$TOPIC"
```

## 3. Xoá sạch toàn bộ dữ liệu Kafka (topic + consumer offset)

Kafka không dùng volume, nên xoá container là xoá sạch dữ liệu.

```bash
cd /d/APP/commit_apps/mini_app

# CẢNH BÁO: xoá hết topic và consumer group của Kafka
docker compose rm -sf kafka kafka_ui

# Tạo lại Kafka và topic
bash kafka_gitops/apply_local.sh
```

## 4. Reset offset consumer group (đọc lại message từ đầu)

```bash
cd /d/APP/commit_apps/mini_app

# Xem danh sách group
MSYS_NO_PATHCONV=1 docker compose exec -T kafka \
  /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server kafka:29092 --list

# Reset một group về đầu topic
MSYS_NO_PATHCONV=1 docker compose exec -T kafka \
  /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server kafka:29092 \
  --group order_service --reset-offsets --to-earliest --execute --all-topics
```

Thay `order_service` bằng `payment_order_service` hoặc `payment_worker_service` nếu cần.

## 5. Kiểm tra lại

```bash
# Danh sách topic
MSYS_NO_PATHCONV=1 docker compose exec -T kafka \
  /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:29092 --list

# Chi tiết một topic (partition, message)
MSYS_NO_PATHCONV=1 docker compose exec -T kafka \
  /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:29092 \
  --describe --topic order.order_placed.command.notification
```
