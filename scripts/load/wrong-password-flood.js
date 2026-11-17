// Test B (Decision 153): a flood of sign-ins with wrong passwords for addresses that do not exist, from many networks.
// The expensive part of a sign-in is the password check, and an unknown address is checked against a decoy, so a flood costs the
// server the same as real sign-ins. This shows whether other pages still answer while it runs.
//   20 sign-ins a second for one minute, each from a different network and for a different address;
//   one student reads /api/profile every second at the same time.
// Pass: the reader's requests stay under 2 seconds and none fails; the flood is answered 401, 429 or 503 and the server does not stop.
//
// Laptop stack only, straight at the backend's port, as in sign-in-burst.js.
//   k6 run -e BASE=http://localhost:8080 -e EMAIL=load.student@example.test -e PASSWORD='...' scripts/load/wrong-password-flood.js
import http from 'k6/http'
import { check, sleep } from 'k6'

const BASE = __ENV.BASE || 'http://localhost:8080'

export const options = {
  scenarios: {
    flood: { executor: 'constant-arrival-rate', rate: 20, timeUnit: '1s', duration: '1m', preAllocatedVUs: 60, maxVUs: 200, exec: 'flood' },
    reader: { executor: 'constant-vus', vus: 1, duration: '1m', exec: 'reader' },
  },
  thresholds: { 'http_req_duration{kind:read}': ['p(95)<2000'], 'http_req_failed{kind:read}': ['rate==0'] },
}

export function setup() {
  const login = http.post(
    `${BASE}/api/auth/login`,
    JSON.stringify({ email: __ENV.EMAIL, password: __ENV.PASSWORD }),
    { headers: { 'Content-Type': 'application/json', 'X-Client-IP': '203.0.113.9' } },
  )
  return { token: login.json('accessToken') }
}

export function flood() {
  const n = __ITER
  const headers = { 'Content-Type': 'application/json', 'X-Client-IP': `192.0.2.${(n % 250) + 1}` }
  const r = http.post(
    `${BASE}/api/auth/login`,
    JSON.stringify({ email: `nobody.${__VU}.${n}@example.test`, password: 'Not-A-Real-Password-1!' }),
    { headers, tags: { kind: 'flood' } },
  )
  check(r, { 'refused, not crashed': (x) => [401, 429, 503].includes(x.status) })
}

export function reader(data) {
  const r = http.get(`${BASE}/api/profile`, {
    headers: { Authorization: `Bearer ${data.token}`, 'X-Client-IP': '203.0.113.9' },
    tags: { kind: 'read' },
  })
  check(r, { 'profile read': (x) => x.status === 200 })
  sleep(1)
}
