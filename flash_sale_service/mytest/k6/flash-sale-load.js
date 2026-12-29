import http from 'k6/http';
import { check } from 'k6';
import exec from 'k6/execution';

const baseUrl = __ENV.BASE_URL || 'http://localhost:6019';
const campaignId = __ENV.CAMPAIGN_ID;
const accounts = (__ENV.ACCOUNT_IDS || '').split(',').filter(Boolean).map(Number);
if (!campaignId || accounts.length === 0 || accounts.some(id => !Number.isSafeInteger(id) || id <= 0)) {
  throw new Error('Set CAMPAIGN_ID and ACCOUNT_IDS to an active campaign and seeded payment accounts');
}

http.setResponseCallback(http.expectedStatuses(202, 409));
export const options = {
  scenarios: {
    buy: { executor: 'shared-iterations', vus: 50, iterations: 500, maxDuration: '3m' },
  },
  thresholds: { checks: ['rate==1'], http_req_failed: ['rate<0.01'] },
};

export default function () {
  const iteration = exec.scenario.iterationInTest;
  const response = http.post(`${baseUrl}/api/v1/flash-sales/${campaignId}/purchases`,
    JSON.stringify({ accountId: accounts[iteration % accounts.length], quantity: 1 }),
    { headers: { 'Content-Type': 'application/json', 'Idempotency-Key': `${campaignId}-${iteration}` } });
  check(response, {
    'accepted or quota/customer conflict': r => r.status === 202 || r.status === 409,
    'accepted request has durable reservation': r => r.status !== 202 || Boolean(r.json('data.id')),
  });
}
