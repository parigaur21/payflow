export type Session = { accessToken: string; expiresAt: string; userId: string; email: string; fullName: string; role: 'USER' | 'ADMIN' }
export type Wallet = { accountId: string; currency: string; balancePaise: number }
export type HistoryItem = {
  cursor: number
  paymentId: string
  type: 'TOP_UP' | 'TRANSFER' | 'REFUND'
  direction: 'DEBIT' | 'CREDIT'
  amountPaise: number
  balanceAfterPaise: number
  otherParty: string | null
  note: string | null
  refunded: boolean
  createdAt: string
}
export type HistoryPage = { items: HistoryItem[]; nextCursor: number | null }
export type Notification = { id: number; message: string; createdAt: string }
export type AdminPayment = {
  paymentId: string
  type: HistoryItem['type']
  amountPaise: number
  fromEmail: string | null
  toEmail: string | null
  note: string | null
  refunded: boolean
  createdAt: string
}
export type ReconciliationRun = { id: number; ranAt: string; accountsChecked: number; mismatchedAccounts: number; totalBalancePaise: number }

export class ApiError extends Error {
  constructor(
    readonly status: number,
    message: string,
    readonly fields: Record<string, string> = {},
  ) {
    super(message)
  }
}

// sessionStorage: the login ends when the tab closes. Script on this page could still read it,
// so the app loads no third-party scripts.
const STORE = 'payflow-session'
let session: Session | null = readSession()
let onExpired = () => {}

function readSession(): Session | null {
  try {
    const saved = JSON.parse(sessionStorage.getItem(STORE) ?? 'null') as Session | null
    return saved && Date.parse(saved.expiresAt) > Date.now() ? saved : null
  } catch {
    return null
  }
}

export const currentSession = () => session

export function saveSession(next: Session | null) {
  session = next
  if (next) sessionStorage.setItem(STORE, JSON.stringify(next))
  else sessionStorage.removeItem(STORE)
}

export function whenSessionExpires(callback: () => void) {
  onExpired = callback
}

async function call<T>(method: string, path: string, body?: unknown, headers: Record<string, string> = {}): Promise<T> {
  let response: Response
  try {
    response = await fetch('/api' + path, {
      method,
      headers: {
        ...(body === undefined ? {} : { 'Content-Type': 'application/json' }),
        ...(session ? { Authorization: `Bearer ${session.accessToken}` } : {}),
        ...headers,
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    })
  } catch {
    throw new ApiError(0, 'Could not reach PayFlow. Check your connection and try again.')
  }
  const data = await response.json().catch(() => null)
  if (!response.ok) {
    if (response.status === 401 && session) onExpired()
    throw new ApiError(response.status, data?.detail ?? 'Something went wrong. Try again.', data?.errors)
  }
  return data as T
}

const idempotent = (key: string) => ({ 'Idempotency-Key': key })

export const api = {
  register: (email: string, password: string, fullName: string) => call<Session>('POST', '/auth/register', { email, password, fullName }),
  login: (email: string, password: string) => call<Session>('POST', '/auth/login', { email, password }),
  wallet: () => call<Wallet>('GET', '/wallet'),
  payments: (before?: number) => call<HistoryPage>('GET', '/payments' + (before ? `?before=${before}` : '')),
  notifications: () => call<Notification[]>('GET', '/notifications'),
  topUp: (key: string, amountPaise: number) => call('POST', '/top-ups', { amountPaise }, idempotent(key)),
  transfer: (key: string, toEmail: string, amountPaise: number, note: string) =>
    call('POST', '/transfers', { toEmail, amountPaise, note }, idempotent(key)),
  adminPayments: () => call<AdminPayment[]>('GET', '/admin/payments'),
  refund: (paymentId: string) => call('POST', `/admin/payments/${paymentId}/refund`),
  reconciliations: () => call<ReconciliationRun[]>('GET', '/admin/reconciliations'),
  reconcile: () => call<ReconciliationRun>('POST', '/admin/reconciliations'),
}
