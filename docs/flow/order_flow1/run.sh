#!/usr/bin/env bash
# Run from Git Bash. Keep this terminal open; Ctrl+C stops owned JVMs.
set -Eeuo pipefail

FLOW_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd -- "$FLOW_DIR/../../.." && pwd)"
EXPECTED_BRANCH=order_flow1
RUNTIME="$ROOT/build/order_flow1"
SERVICES=(config_service auth_service inventory_service shipping_service
  transaction_service payment_worker_service payment_order_service
  notification_service order_service api_gateway)
PORTS=(6001 6003 6004 6007 6014 6015 6006 6012 6005 6002)
PIDS=()
NAMES=()
SKIP_BUILD=0
SKIP_INFRA=0
ALLOW_BRANCH=0
DRY_RUN=0
START_TIMEOUT="${FLOW_START_TIMEOUT:-180}"
export TRANSACTION_SETTLEMENT_ACCOUNT="${TRANSACTION_SETTLEMENT_ACCOUNT:-00000000-0000-4000-8000-000000000001}"

usage() {
  cat <<'HELP'
Usage: bash docs/flow/order_flow1/run.sh [options]
  --dry-run       Show branch, service list and commands without starting anything
  --skip-build    Reuse existing bootJar files (run without this after code changes)
  --skip-infra    Use existing local PostgreSQL, Redis and Kafka
  --allow-branch  Explicitly allow running this flow on another branch
  -h, --help      Show help

Default: check branch/ports, build bootJars, start Docker dependencies,
then start JVMs in dependency order. Ctrl+C stops only these JVMs.
Docker containers remain running. Logs: build/order_flow1/logs/*.log
Default receiver: order_settlement, seeded by auth_service Liquibase.
Optional override: export TRANSACTION_SETTLEMENT_ACCOUNT=<existing-account-uuid>
HELP
}
die() { printf 'ERROR: %s\n' "$*" >&2; exit 1; }
for arg in "$@"; do
  case "$arg" in
    --dry-run) DRY_RUN=1 ;;
    --skip-build) SKIP_BUILD=1 ;;
    --skip-infra) SKIP_INFRA=1 ;;
    --allow-branch) ALLOW_BRANCH=1 ;;
    -h|--help) usage; exit 0 ;;
    *) usage >&2; die "Unknown option: $arg" ;;
  esac
done
cd "$ROOT"
BRANCH="$(git branch --show-current)"
[[ "$BRANCH" == "$EXPECTED_BRANCH" || "$ALLOW_BRANCH" == 1 ]] ||
  die "Expected branch $EXPECTED_BRANCH, found ${BRANCH:-detached HEAD}. Use --allow-branch explicitly."
[[ "$START_TIMEOUT" =~ ^[1-9][0-9]*$ ]] || die 'FLOW_START_TIMEOUT must be positive seconds.'
TASKS=()
for service in "${SERVICES[@]}"; do TASKS+=(":$service:bootJar"); done
printf 'Branch: %s\nServices (startup order):\n' "$BRANCH"
for i in "${!SERVICES[@]}"; do printf '  %-28s %s\n' "${SERVICES[$i]}" "${PORTS[$i]}"; done
if (( DRY_RUN )); then
  (( SKIP_BUILD )) || printf 'Build: bash gradlew --console=plain %s\n' "${TASKS[*]}"
  (( SKIP_INFRA )) || printf 'Infrastructure: docker compose up -d postgres redis kafka\n'
  printf 'Run: java -Xms64m -Xmx384m -jar <service>/build/libs/<bootJar>\nLogs: %s/logs\n' "$RUNTIME"
  exit 0
fi

command -v java >/dev/null || die 'Install JDK 21 and put java on PATH.'
command -v curl >/dev/null || die 'curl is required (included in Git Bash).'
if [[ -z "${TRANSACTION_SETTLEMENT_ACCOUNT:-}" ]]; then
  die 'Set TRANSACTION_SETTLEMENT_ACCOUNT to an existing receiver account UUID before starting. See README.md.'
elif [[ ! "$TRANSACTION_SETTLEMENT_ACCOUNT" =~ ^[[:xdigit:]]{8}-[[:xdigit:]]{4}-[[:xdigit:]]{4}-[[:xdigit:]]{4}-[[:xdigit:]]{12}$ ]]; then
  die 'TRANSACTION_SETTLEMENT_ACCOUNT must be a UUID.'
fi
if (( ! SKIP_INFRA )); then
  command -v docker >/dev/null || die 'Docker Desktop is required, or use --skip-infra.'
  docker compose version >/dev/null
  docker info >/dev/null 2>&1 || die 'Start Docker Desktop first.'
fi
port_open() { (echo >"/dev/tcp/127.0.0.1/$1") >/dev/null 2>&1; }
for port in "${PORTS[@]}"; do
  if port_open "$port"; then die "Port $port is occupied. Stop the existing service first."; fi
done


mkdir -p "$RUNTIME/logs"
mkdir "$RUNTIME/runner.lock" 2>/dev/null ||
  die "Another runner owns $RUNTIME/runner.lock. After a forced terminal close, verify old JVMs stopped before removing this empty lock directory."
cleanup() {
  local result=$? pid winpid i
  trap - EXIT INT TERM
  for ((i=${#PIDS[@]}-1; i>=0; i--)); do
    pid="${PIDS[$i]}"
    if kill -0 "$pid" 2>/dev/null; then
      printf 'Stopping %s (PID %s)\n' "${NAMES[$i]}" "$pid"
      case "$(uname -s)" in
        MINGW*|MSYS*)
          winpid="$(ps -p "$pid" 2>/dev/null | awk 'NR == 1 {for (i=1; i<=NF; i++) if ($i == "WINPID") col=i} NR > 1 && col {print $col}')"
          if [[ "$winpid" =~ ^[0-9]+$ ]]; then
            MSYS_NO_PATHCONV=1 taskkill.exe /PID "$winpid" /T /F >/dev/null 2>&1 || true
          else
            kill "$pid" 2>/dev/null || true
          fi ;;
        *) kill "$pid" 2>/dev/null || true ;;
      esac
    fi
  done
  rmdir "$RUNTIME/runner.lock" 2>/dev/null || true
  exit "$result"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

if (( ! SKIP_BUILD )); then
  bash "$ROOT/gradlew" --console=plain "${TASKS[@]}"
fi
# Resolve all executable jars before starting any service.
JARS=()
shopt -s nullglob
for service in "${SERVICES[@]}"; do
  candidates=()
  for jar in "$ROOT/$service/build/libs/"*.jar; do
    [[ "$jar" == *-plain.jar ]] || candidates+=("$jar")
  done
  [[ ${#candidates[@]} == 1 ]] || die "Expected exactly one bootJar for $service; rebuild or clean its build/libs."
  JARS+=("${candidates[0]}")
done

wait_for() {
  local label="$1" deadline=$((SECONDS + START_TIMEOUT))
  shift
  until "$@"; do
    (( SECONDS < deadline )) || die "Timed out waiting for $label."
    sleep 2
  done
}
if (( ! SKIP_INFRA )); then
  docker compose -f "$ROOT/docker-compose.yml" up -d postgres redis kafka
  postgres_ready() {
    docker compose exec -T postgres pg_isready -U ecommerce_user -d postgres >/dev/null 2>&1
  }
  wait_for PostgreSQL postgres_ready
  # Existing Docker volumes may predate the database initialization loop.
  # Only create missing databases; never reset schemas or data.
  for service in "${SERVICES[@]}"; do
    [[ "$service" == config_service || "$service" == api_gateway ]] && continue
    exists="$(docker compose exec -T postgres psql -U ecommerce_user -d postgres -Atc \
      "SELECT 1 FROM pg_database WHERE datname = '$service'")"
    if [[ "$exists" != *1* ]]; then
      printf 'Creating missing database: %s\n' "$service"
      # The compose initialization loop may concurrently create the same database.
      docker compose exec -T postgres createdb -U ecommerce_user "$service" ||
        docker compose exec -T postgres psql -U ecommerce_user -d "$service" -c 'SELECT 1' >/dev/null
    fi
  done
  # Postgres health alone can turn green before the custom database loop finishes.
  database_ready() {
    local service
    for service in "${SERVICES[@]}"; do
      [[ "$service" == config_service || "$service" == api_gateway ]] && continue
      docker compose exec -T postgres psql -U ecommerce_user -d "$service" -c 'SELECT 1' >/dev/null 2>&1 || return 1
    done
  }
  redis_ready() { docker compose exec -T redis redis-cli ping 2>/dev/null | grep -q PONG; }
  kafka_ready() {
    MSYS_NO_PATHCONV=1 docker compose exec -T kafka /opt/kafka/bin/kafka-topics.sh \
      --bootstrap-server localhost:29092 --list >/dev/null 2>&1
  }
  wait_for 'PostgreSQL databases' database_ready
  wait_for Redis redis_ready
  wait_for Kafka kafka_ready
else
  printf 'Using existing infrastructure; service databases must already exist.\n'
  for port in 5432 6379 9092; do
    port_open "$port" || die "Infrastructure port $port is not listening."
  done
fi

for i in "${!SERVICES[@]}"; do
  service="${SERVICES[$i]}"
  port="${PORTS[$i]}"
  logfile="$RUNTIME/logs/$service.log"
  printf 'Starting %s on %s (log: %s)\n' "$service" "$port" "$logfile"
  java -Xms64m -Xmx384m -jar "${JARS[$i]}" >"$logfile" 2>&1 &
  pid=$!
  PIDS+=("$pid")
  NAMES+=("$service")
  deadline=$((SECONDS + START_TIMEOUT))
  until grep -qE 'Started .* in .* seconds' "$logfile" && port_open "$port"; do
    if ! kill -0 "$pid" 2>/dev/null; then
      tail -n 50 "$logfile" >&2
      die "$service exited during startup."
    fi
    (( SECONDS < deadline )) || { tail -n 50 "$logfile" >&2; die "$service startup timed out."; }
    sleep 2
  done
  # Inventory and notification need the Config Server HTTP endpoint ready.
  if [[ "$service" == config_service ]]; then
    config_ready() {
      curl --silent --fail --max-time 5 --user "${CONFIG_USER:-config}:${CONFIG_PASSWORD:-config-dev-password}" \
        'http://localhost:6001/inventory_service/default' >/dev/null
    }
    wait_for 'Config Server' config_ready
  fi
done
printf '\nFlow started. Gateway: http://localhost:6002\nCtrl+C stops these JVMs; Docker dependencies stay running.\n'
while :; do
  for i in "${!PIDS[@]}"; do
    kill -0 "${PIDS[$i]}" 2>/dev/null || die "${NAMES[$i]} exited. See $RUNTIME/logs/${NAMES[$i]}.log"
  done
  sleep 2
done
