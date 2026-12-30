import { useCallback, useEffect, useState } from 'react'
import { api, ApiError, type HistoryItem, type Notification, type Wallet } from './api'
import { formatPaise } from './money'
import { PayForm } from './PayForm'

const when = new Intl.DateTimeFormat('en-IN', { day: 'numeric', month: 'short', hour: 'numeric', minute: '2-digit' })

function title(item: HistoryItem): string {
  if (item.type === 'TOP_UP') return 'Test money added'
  if (item.type === 'REFUND') return item.direction === 'CREDIT' ? `Refund from ${item.otherParty}` : `Returned to ${item.otherParty}`
  return item.direction === 'CREDIT' ? `From ${item.otherParty}` : `To ${item.otherParty}`
}

export function WalletPage() {
  const [wallet, setWallet] = useState<Wallet | null>(null)
  const [items, setItems] = useState<HistoryItem[]>([])
  const [cursor, setCursor] = useState<number | null>(null)
  const [notifications, setNotifications] = useState<Notification[]>([])
  const [error, setError] = useState('')
  const [done, setDone] = useState('')

  const refresh = useCallback(async () => {
    try {
      const [w, page, n] = await Promise.all([api.wallet(), api.payments(), api.notifications()])
      setWallet(w)
      setItems(page.items)
      setCursor(page.nextCursor)
      setNotifications(n)
      setError('')
    } catch (e) {
      setError((e as ApiError).message)
    }
  }, [])

  useEffect(() => { void refresh() }, [refresh])

  // Notifications arrive a moment after the payment, so look again shortly after.
  useEffect(() => {
    const load = () => api.notifications().then(setNotifications, () => {})
    const soon = done ? setTimeout(load, 2500) : undefined
    const regularly = setInterval(load, 30_000)
    return () => { clearTimeout(soon); clearInterval(regularly) }
  }, [done])

  async function loadMore() {
    try {
      const page = await api.payments(cursor!)
      setItems((old) => [...old, ...page.items])
      setCursor(page.nextCursor)
    } catch (e) {
      setError((e as ApiError).message)
    }
  }

  function paid(message: string) {
    setDone(message)
    void refresh()
  }

  return (
    <main className="wallet">
      <section className="balance">
        <h1>Balance</h1>
        <p className="amount">{wallet ? formatPaise(wallet.balancePaise) : 'Loading'}</p>
        <p role="status">{done}</p>
        {error && <p role="alert">{error} <button className="quiet" onClick={refresh}>Try again</button></p>}
      </section>
      <div className="forms">
        <PayForm kind="send" onPaid={paid} />
        <PayForm kind="add" onPaid={paid} />
      </div>
      <section className="card history">
        <h2>Payments</h2>
        {wallet && items.length === 0 && <p>No payments yet. Add some test money to begin.</p>}
        <ul>
          {items.map((item) => (
            <li key={item.cursor}>
              <div>
                <strong>{title(item)}</strong> {item.refunded && <span className="tag">Refunded</span>}
                <small>{when.format(new Date(item.createdAt))}{item.note && item.type === 'TRANSFER' ? ` · ${item.note}` : ''}</small>
              </div>
              <div className="numbers">
                <span className={item.direction === 'CREDIT' ? 'in' : 'out'}>{item.direction === 'CREDIT' ? '+' : '−'}{formatPaise(item.amountPaise)}</span>
                <small>Balance {formatPaise(item.balanceAfterPaise)}</small>
              </div>
            </li>
          ))}
        </ul>
        {cursor && <button className="quiet" onClick={loadMore}>Show older payments</button>}
      </section>
      <section className="card notes">
        <h2>Notifications</h2>
        {notifications.length === 0 && <p>Nothing new.</p>}
        <ul>
          {notifications.map((n) => <li key={n.id}><div>{n.message}<small>{when.format(new Date(n.createdAt))}</small></div></li>)}
        </ul>
      </section>
    </main>
  )
}
