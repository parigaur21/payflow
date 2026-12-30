// Checks a running PayFlow from the outside: node deploy/smoke.mjs http://localhost:3000
const base = process.argv[2] ?? 'http://localhost:3000'
const run = crypto.randomUUID().slice(0, 8)

async function call(method, path, { token, key, body } = {}) {
  const response = await fetch(base + path, {
    method,
    headers: {
      ...(body && { 'Content-Type': 'application/json' }),
      ...(token && { Authorization: `Bearer ${token}` }),
      ...(key && { 'Idempotency-Key': key }),
    },
    body: body && JSON.stringify(body),
  })
  return { status: response.status, data: await response.json().catch(() => null) }
}

function check(name, actual, expected) {
  if (actual !== expected) throw new Error(`FAIL ${name}: expected ${expected}, got ${actual}`)
  console.log(`ok   ${name}`)
}

const register = (name) => call('POST', '/api/auth/register', {
  body: { email: `smoke-${name}-${run}@example.com`, password: crypto.randomUUID(), fullName: `Smoke ${name}` },
})
const balance = async (token) => (await call('GET', '/api/wallet', { token })).data.balancePaise

check('web page loads', (await fetch(base)).status, 200)
const a = await register('a')
const b = await register('b')
check('register', a.status, 201)
check('wallet needs login', (await call('GET', '/api/wallet')).status, 401)
const [asha, ravi] = [a.data.accessToken, b.data.accessToken]
check('top up', (await call('POST', '/api/top-ups', { token: asha, key: `top-${run}-1`, body: { amountPaise: 10000 } })).status, 201)
const transfer = { token: asha, key: `send-${run}-1`, body: { toEmail: b.data.email, amountPaise: 2500 } }
check('transfer', (await call('POST', '/api/transfers', transfer)).status, 201)
check('same transfer again is a replay', (await call('POST', '/api/transfers', transfer)).status, 200)
check('sender paid once', await balance(asha), 7500)
check('receiver got it once', await balance(ravi), 2500)
check('user cannot open admin', (await call('GET', '/api/admin/payments', { token: asha })).status, 403)

let messages = []
for (let i = 0; i < 20 && messages.length === 0; i++) {
  await new Promise((r) => setTimeout(r, 1000))
  messages = (await call('GET', '/api/notifications', { token: ravi })).data
}
check('receiver is notified', messages[0]?.message, 'You received ₹25.00 from Smoke a')
