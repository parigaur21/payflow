// Random transfers between 50 users. Start PayFlow with high limits first:
//   AUTH_PER_MINUTE=100000 PAYMENTS_PER_MINUTE=1000000 docker compose up -d --build
//   docker run --rm -i --network payflow_default grafana/k6 run - < deploy/load/transfers.js
import { check } from 'k6'
import http from 'k6/http'

const base = __ENV.BASE_URL || 'http://web:8080'
const json = (token, key) => ({
  headers: { 'Content-Type': 'application/json', ...(token && { Authorization: `Bearer ${token}` }), ...(key && { 'Idempotency-Key': key }) },
})

export const options = {
  scenarios: { transfers: { executor: 'constant-vus', vus: Number(__ENV.VUS || 20), duration: __ENV.DURATION || '30s' } },
  thresholds: { http_req_failed: ['rate<0.001'], 'http_req_duration{name:transfer}': ['p(95)<500'] },
}

export function setup() {
  const run = Date.now()
  return Array.from({ length: 50 }, (_, i) => {
    const email = `load-${run}-${i}@example.com`
    const user = http.post(`${base}/api/auth/register`, JSON.stringify({ email, password: 'load-test-only', fullName: `Load ${i}` }), json()).json()
    http.post(`${base}/api/top-ups`, '{"amountPaise":10000000}', json(user.accessToken, `load-${run}-${i}`))
    return { email, token: user.accessToken }
  })
}

export default function (users) {
  const from = Math.floor(Math.random() * users.length)
  const to = (from + 1 + Math.floor(Math.random() * (users.length - 1))) % users.length
  const key = `t-${Date.now()}-${__VU}-${__ITER}`
  const response = http.post(`${base}/api/transfers`, JSON.stringify({ toEmail: users[to].email, amountPaise: 1 }),
    { ...json(users[from].token, key), tags: { name: 'transfer' } })
  check(response, { 'transfer created': (r) => r.status === 201 })
}
