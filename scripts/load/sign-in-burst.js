// Test A (Decision 153): a class signs in together, then opens a page.
//   100 students sign in within 10 seconds, from 20 different networks, then read their profile.
// Pass: no failed request, and 95% of requests under 2 seconds.
//
// Run against the LAPTOP stack only, straight at the backend's own port (never through Caddy: Caddy gives every request the same address
// of origin, so the limiter would see one network and hold it up after 30 addresses; and never at the live site).
//   k6 run -e BASE=http://localhost:8080 -e EMAIL=load.student@example.test -e PASSWORD='...' scripts/load/sign-in-burst.js
// The account must exist and have the password given. Its password is not kept in this repository.
import http from 'k6/http'
import { check } from 'k6'

const BASE = __ENV.BASE || 'http://localhost:8080'

export const options = {
  scenarios: {
    class: { executor: 'per-vu-iterations', vus: 100, iterations: 1, maxDuration: '1m' },
  },
  thresholds: { http_req_failed: ['rate==0'], http_req_duration: ['p(95)<2000'] },
}

export default function () {
  // ClientOrigin trusts X-Client-IP on the backend's own port: twenty networks of five students each
  const origin = `198.51.100.${(__VU % 20) + 1}`
  const headers = { 'Content-Type': 'application/json', 'X-Client-IP': origin }
  const login = http.post(
    `${BASE}/api/auth/login`,
    JSON.stringify({ email: __ENV.EMAIL, password: __ENV.PASSWORD, keepSignedIn: false }),
    { headers },
  )
  check(login, { 'signed in': (r) => r.status === 200 })
  if (login.status !== 200) return
  const token = login.json('accessToken')
  const profile = http.get(`${BASE}/api/profile`, { headers: { Authorization: `Bearer ${token}`, 'X-Client-IP': origin } })
  check(profile, { 'profile read': (r) => r.status === 200 })
}
