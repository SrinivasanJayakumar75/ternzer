// k6 load-test scaffold. Example:
//   k6 run -e DP_URL=https://console.example.com -e VUS=100 -e DURATION=5m \
//     -e DP_EMAIL=load@example.com -e DP_PASSWORD=... scripts/load-test.js
import http from 'k6/http';
import { check, sleep } from 'k6';

const base = (__ENV.DP_URL || 'http://localhost:3000').replace(/\/+$/, '');
const vus = Number(__ENV.VUS || 100);
const duration = __ENV.DURATION || '5m';
const email = __ENV.DP_EMAIL || '';
const password = __ENV.DP_PASSWORD || '';

export const options = {
  scenarios: {
    browse: {
      executor: 'ramping-vus',
      startVUs: 1,
      stages: [
        { duration: '30s', target: Math.max(1, Math.floor(vus / 4)) },
        { duration: '1m', target: vus },
        { duration: duration, target: vus },
        { duration: '30s', target: 0 },
      ],
      exec: 'browse',
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<1500'],
  },
};

export function browse() {
  const config = http.get(`${base}/api/v1/public/config`);
  check(config, { 'public config 200': (r) => r.status === 200 });
  const landing = http.get(`${base}/`);
  check(landing, { 'landing 200': (r) => r.status === 200 });
  if (email && password) {
    const login = http.post(
      `${base}/api/v1/auth/login`,
      JSON.stringify({ email, password }),
      { headers: { 'Content-Type': 'application/json' } },
    );
    check(login, { 'login 200': (r) => r.status === 200 });
    const me = http.get(`${base}/api/v1/auth/me`);
    check(me, { 'me 200': (r) => r.status === 200 });
  }
  sleep(Math.random() * 2 + 1);
}
