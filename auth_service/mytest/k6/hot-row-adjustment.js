import http from 'k6/http';
import { check } from 'k6';

// Hot-row demo: every request does
//   UPDATE account_balance SET balance = balance + amount, version = version + 1, ...
//   WHERE account_id = ?
// inside one transaction (@Transactional executeAdjustment), so all VUs queue on the SAME row lock.
//
// Docker (Linux/CI):  docker run --rm -i --network host grafana/k6 run - < hot-row-adjustment.js
// Docker Desktop:     docker run --rm -i grafana/k6 run -e BASE_URL=http://host.docker.internal:6003 - < hot-row-adjustment.js
// Local k6:           k6 run -e BASE_URL=http://localhost:6003 auth_service/mytest/k6/hot-row-adjustment.js
//
// Knobs:
//   VUS=5     -> lock contention: requests serialize on the row, p95 explodes, no errors
//   VUS=50    -> pool exhaustion: Hikari(10) > Postgres max_connections, connection errors
//   DIRECTION=CREDIT (always matches) | DEBIT (needs enough balance)
const BASE_URL = __ENV.BASE_URL || 'http://host.docker.internal:6003';
const ACCOUNT_ID = Number(__ENV.ACCOUNT_ID || '2'); // 2 = superadmin seed, 11 = rich2
const DIRECTION = __ENV.DIRECTION || 'CREDIT';
const AMOUNT = Number(__ENV.AMOUNT || '1');
const CURRENCY = __ENV.CURRENCY || 'VND';

export const options = {
  scenarios: {
    hot_row: {
      executor: 'constant-vus',
      vus: Number(__ENV.VUS || '5'),
      duration: __ENV.DURATION || '30s',
    },
  },
  thresholds: {
    // Lock contention shows up as latency, not errors; keep the error budget tight
    // so pool exhaustion (VUS >> Hikari) fails loudly instead.
    http_req_failed: ['rate<0.01'],
  },
};

export default function () {
  // Idempotency-Key must equal operationKey; keep it unique per request so every
  // call really reaches the UPDATE instead of short-circuiting on replay.
  const key = `op-${__VU}-${__ITER}-${Date.now()}`;
  const body = JSON.stringify({
    messageId: `msg-${key}`,
    operationKey: key,
    accountId: ACCOUNT_ID,
    direction: DIRECTION,
    amount: AMOUNT,
    currency: CURRENCY,
    schemaVersion: 1,
  });

  const res = http.post(`${BASE_URL}/internal/v1/accounts/adjustments`, body, {
    headers: {
      'Content-Type': 'application/json',
      'Idempotency-Key': key,
    },
    timeout: '60s',
  });

  check(res, {
    'status 200': (r) => r.status === 200,
    'succeeded': (r) => {
      try {
        return r.json('succeeded') === true;
      } catch (e) {
        return false;
      }
    },
  });
}
