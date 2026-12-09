#!/usr/bin/env bash
# Local Kafka topics: mỗi lần chạy sẽ XÓA HẾT topic (trừ __*) rồi tạo lại từ topics file.
set -euo pipefail

if (( BASH_VERSINFO[0] < 4 || (BASH_VERSINFO[0] == 4 && BASH_VERSINFO[1] < 4) )); then
  echo "Cần bash >= 4.4 (hiện tại: $BASH_VERSION). Trên macOS: brew install bash" >&2
  exit 1
fi

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
COMPOSE_FILE="${COMPOSE_FILE:-"$SCRIPT_DIR/../docker-compose.yml"}"
TOPICS_FILE="${TOPICS_FILE:-"$SCRIPT_DIR/topics.local.yaml"}"
CLUSTER="${CLUSTER:-}"
BOOTSTRAP_SERVER="${BOOTSTRAP_SERVER:-}"
SKIP_START="${SKIP_START:-false}"
VALIDATE_ONLY="${VALIDATE_ONLY:-false}"

KAFKA_TOPICS="/opt/kafka/bin/kafka-topics.sh"

DEFAULT_PARTITIONS=""
DEFAULT_REPLICATION_FACTOR=""
declare -A DEFAULT_CONFIG=()

TOPIC_NAMES=()
declare -A TOPIC_PARTITIONS=()
declare -A TOPIC_REPLICATION_FACTORS=()
declare -A TOPIC_CONFIG=()

trim() {
  local value="$1"
  value="${value#"${value%%[![:space:]]*}"}"
  value="${value%"${value##*[![:space:]]}"}"
  value="${value%\"}"
  value="${value#\"}"
  value="${value%\'}"
  value="${value#\'}"
  printf '%s' "$value"
}

parse_topics_file() {
  local section=""
  local subsection=""
  local current_topic=""

  while IFS= read -r raw_line || [[ -n "$raw_line" ]]; do
    raw_line="${raw_line%$'\r'}"   # chịu được file CRLF
    local line="${raw_line%%#*}"
    [[ -z "$(trim "$line")" ]] && continue

    local indent=0
    if [[ "$line" =~ ^( *) ]]; then
      indent="${#BASH_REMATCH[1]}"
    fi

    local stripped
    stripped="$(trim "$line")"

    if [[ "$indent" -eq 0 && "$stripped" =~ ^([^:]+):(.*)$ ]]; then
      section="$(trim "${BASH_REMATCH[1]}")"
      subsection=""
      local value
      value="$(trim "${BASH_REMATCH[2]}")"

      case "$section" in
        cluster) CLUSTER="${CLUSTER:-$value}" ;;
        bootstrapServer) BOOTSTRAP_SERVER="${BOOTSTRAP_SERVER:-$value}" ;;
      esac

      continue
    fi

    if [[ "$section" == "defaults" ]]; then
      if [[ "$indent" -eq 2 && "$stripped" =~ ^([^:]+):(.*)$ ]]; then
        local key value
        key="$(trim "${BASH_REMATCH[1]}")"
        value="$(trim "${BASH_REMATCH[2]}")"
        subsection=""

        case "$key" in
          partitions) DEFAULT_PARTITIONS="$value" ;;
          replicationFactor) DEFAULT_REPLICATION_FACTOR="$value" ;;
          config) subsection="defaults.config" ;;
        esac

        continue
      fi

      if [[ "$indent" -eq 4 && "$subsection" == "defaults.config" && "$stripped" =~ ^([^:]+):(.*)$ ]]; then
        local key value
        key="$(trim "${BASH_REMATCH[1]}")"
        value="$(trim "${BASH_REMATCH[2]}")"
        DEFAULT_CONFIG["$key"]="$value"
        continue
      fi
    fi

    if [[ "$section" == "topics" ]]; then
      if [[ "$indent" -eq 2 && "$stripped" =~ ^-\ +([^:]+):(.*)$ ]]; then
        local key value
        key="$(trim "${BASH_REMATCH[1]}")"
        value="$(trim "${BASH_REMATCH[2]}")"
        subsection=""

        if [[ "$key" == "name" ]]; then
          current_topic="$value"
          TOPIC_NAMES+=("$current_topic")
        fi

        continue
      fi

      if [[ "$indent" -eq 4 && -n "$current_topic" && "$stripped" =~ ^([^:]+):(.*)$ ]]; then
        local key value
        key="$(trim "${BASH_REMATCH[1]}")"
        value="$(trim "${BASH_REMATCH[2]}")"
        subsection=""

        case "$key" in
          partitions) TOPIC_PARTITIONS["$current_topic"]="$value" ;;
          replicationFactor) TOPIC_REPLICATION_FACTORS["$current_topic"]="$value" ;;
          config) subsection="topics.config" ;;
        esac

        continue
      fi

      if [[ "$indent" -eq 6 && -n "$current_topic" && "$subsection" == "topics.config" && "$stripped" =~ ^([^:]+):(.*)$ ]]; then
        local key value
        key="$(trim "${BASH_REMATCH[1]}")"
        value="$(trim "${BASH_REMATCH[2]}")"
        TOPIC_CONFIG["$current_topic|$key"]="$value"
        continue
      fi
    fi
  done < "$TOPICS_FILE"
}

validate_topics() {
  local seen=" " topic_name partitions replication_factor

  [[ "$DEFAULT_PARTITIONS" =~ ^[0-9]+$ ]] || { echo "defaults.partitions phải là số: '$DEFAULT_PARTITIONS'" >&2; exit 1; }
  [[ "$DEFAULT_REPLICATION_FACTOR" =~ ^[0-9]+$ ]] || { echo "defaults.replicationFactor phải là số: '$DEFAULT_REPLICATION_FACTOR'" >&2; exit 1; }

  for topic_name in "${TOPIC_NAMES[@]}"; do
    [[ -n "$topic_name" ]] || { echo "Có topic với name rỗng." >&2; exit 1; }
    if [[ "$seen" == *" $topic_name "* ]]; then
      echo "Topic bị trùng tên: $topic_name" >&2
      exit 1
    fi
    seen+="$topic_name "

    partitions="${TOPIC_PARTITIONS[$topic_name]:-$DEFAULT_PARTITIONS}"
    replication_factor="${TOPIC_REPLICATION_FACTORS[$topic_name]:-$DEFAULT_REPLICATION_FACTOR}"
    [[ "$partitions" =~ ^[0-9]+$ ]] || { echo "Topic '$topic_name': partitions không hợp lệ: '$partitions'" >&2; exit 1; }
    [[ "$replication_factor" =~ ^[0-9]+$ ]] || { echo "Topic '$topic_name': replicationFactor không hợp lệ: '$replication_factor'" >&2; exit 1; }
  done
}

docker_compose() {
  local compose_path="$COMPOSE_FILE"
  if command -v cygpath >/dev/null 2>&1; then
    # Docker Desktop needs a Windows host path; container paths must stay POSIX.
    compose_path="$(cygpath -am "$COMPOSE_FILE")"
  fi
  MSYS_NO_PATHCONV=1 docker compose -f "$compose_path" "$@"
}

kafka() {
  docker_compose exec -T kafka "$@"
}

wait_for_kafka() {
  echo "Waiting for Kafka at $BOOTSTRAP_SERVER ..."

  for _ in {1..30}; do
    if kafka "$KAFKA_TOPICS" --bootstrap-server "$BOOTSTRAP_SERVER" --list >/dev/null 2>&1; then
      echo "Kafka is ready."
      return
    fi

    sleep 2
  done

  echo "Kafka did not become ready within 60 seconds." >&2
  exit 1
}

# In ra các topic hiện có, bỏ topic nội bộ (__consumer_offsets, ...)
list_user_topics() {
  local all
  all="$(kafka "$KAFKA_TOPICS" --bootstrap-server "$BOOTSTRAP_SERVER" --list)"
  grep -v '^__' <<< "$all" | tr -d '\r' || true
}

wipe_all_topics() {
  local existing topic_name
  existing="$(list_user_topics)"

  if [[ -z "$existing" ]]; then
    echo "No existing topics to delete."
    return
  fi

  echo "Deleting all existing topics ..."
  while IFS= read -r topic_name; do
    [[ -n "$topic_name" ]] || continue
    echo "  deleting '$topic_name'"
    kafka "$KAFKA_TOPICS" \
      --bootstrap-server "$BOOTSTRAP_SERVER" \
      --delete \
      --topic "$topic_name" >/dev/null
  done <<< "$existing"

  # Kafka xóa topic bất đồng bộ -> chờ tới khi thật sự biến mất
  local remaining
  for _ in {1..60}; do
    remaining="$(list_user_topics)"
    if [[ -z "$remaining" ]]; then
      echo "All topics deleted."
      return
    fi
    sleep 1
  done

  echo "Topics vẫn còn sau 60s, dừng lại:" >&2
  echo "$remaining" >&2
  exit 1
}

create_topic() {
  local topic_name="$1"
  local partitions="${TOPIC_PARTITIONS[$topic_name]:-$DEFAULT_PARTITIONS}"
  local replication_factor="${TOPIC_REPLICATION_FACTORS[$topic_name]:-$DEFAULT_REPLICATION_FACTOR}"

  local args=(
    "$KAFKA_TOPICS"
    --bootstrap-server "$BOOTSTRAP_SERVER"
    --create
    --topic "$topic_name"
    --partitions "$partitions"
    --replication-factor "$replication_factor"
  )

  local key composite_key
  # Config mặc định, bị override bởi config riêng của topic nếu có
  for key in "${!DEFAULT_CONFIG[@]}"; do
    args+=(--config "$key=${TOPIC_CONFIG[$topic_name|$key]:-${DEFAULT_CONFIG[$key]}}")
  done
  # Config chỉ có ở topic
  for composite_key in "${!TOPIC_CONFIG[@]}"; do
    [[ "$composite_key" == "$topic_name|"* ]] || continue
    key="${composite_key#"$topic_name|"}"
    [[ -n "${DEFAULT_CONFIG[$key]+x}" ]] && continue
    args+=(--config "$key=${TOPIC_CONFIG[$composite_key]}")
  done

  echo "Creating topic '$topic_name' (partitions=$partitions, replicationFactor=$replication_factor) ..."
  kafka "${args[@]}" >/dev/null
}

[[ -f "$COMPOSE_FILE" ]] || { echo "Compose file not found: $COMPOSE_FILE" >&2; exit 1; }
[[ -f "$TOPICS_FILE" ]] || { echo "Topics file not found: $TOPICS_FILE" >&2; exit 1; }

parse_topics_file

[[ -n "$CLUSTER" ]] || { echo "Topics file is missing cluster." >&2; exit 1; }
[[ -n "$BOOTSTRAP_SERVER" ]] || BOOTSTRAP_SERVER="kafka:29092"
[[ -n "$DEFAULT_PARTITIONS" ]] || { echo "Topics file is missing defaults.partitions." >&2; exit 1; }
[[ -n "$DEFAULT_REPLICATION_FACTOR" ]] || { echo "Topics file is missing defaults.replicationFactor." >&2; exit 1; }
[[ "${#TOPIC_NAMES[@]}" -gt 0 ]] || { echo "Topics file must contain at least one topic." >&2; exit 1; }

validate_topics

if [[ "$VALIDATE_ONLY" == "true" ]]; then
  echo "Topics file is valid for cluster '$CLUSTER'."
  echo "Bootstrap server: $BOOTSTRAP_SERVER"
  echo "Topics: ${#TOPIC_NAMES[@]}"
  for topic_name in "${TOPIC_NAMES[@]}"; do
    echo "  - $topic_name partitions=${TOPIC_PARTITIONS[$topic_name]:-$DEFAULT_PARTITIONS} replicationFactor=${TOPIC_REPLICATION_FACTORS[$topic_name]:-$DEFAULT_REPLICATION_FACTOR}"
  done
  exit 0
fi

if [[ "$SKIP_START" != "true" ]]; then
  docker_compose up -d kafka kafka_ui
fi

wait_for_kafka

echo "warning: toàn bộ topic hiện có (và message trong đó) sẽ bị xóa rồi tạo lại." >&2
wipe_all_topics

for topic_name in "${TOPIC_NAMES[@]}"; do
  create_topic "$topic_name"
done

echo "Local Kafka topics reset and created."