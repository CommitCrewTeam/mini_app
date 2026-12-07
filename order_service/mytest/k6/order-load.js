import http from 'k6/http';
import { check } from 'k6';

// Chạy bằng Docker: mặc định dùng host.docker.internal
// Chạy k6 cài trực tiếp: -e BASE_URL=http://localhost:6005
const BASE_URL = __ENV.BASE_URL || 'http://host.docker.internal:6005';
const ACCOUNT_ID = __ENV.ACCOUNT_ID || '00000000-0000-4000-8000-000000000011'; // rich2
const PRODUCT_ID = __ENV.PRODUCT_ID || '9'; // demo-phone-07, giá 10000, stock 1000
const UNIT_PRICE = Number(__ENV.UNIT_PRICE || 10000);

export const options = {
  scenarios: {
    buy: {
      executor: 'shared-iterations',
      vus: 500,
      iterations: 1000,
      maxDuration: '5m',
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<2000'],
  },
};

const PARAMS = { headers: { 'Content-Type': 'application/json' } };
const BODY = JSON.stringify({
  accountId: ACCOUNT_ID,
  shippingFee: 0,
  items: [{ productId: PRODUCT_ID, quantity: 1, unitPrice: UNIT_PRICE }],
});

export default function () {
  const res = http.post(`${BASE_URL}/api/v1/orders`, BODY, PARAMS);
  check(res, {
    'status 200': (r) => r.status === 200,
    'order PENDING': (r) => {
      try {
        return r.json('data.status') === 'PENDING';
      } catch (e) {
        return false;
      }
    },
  });
}
