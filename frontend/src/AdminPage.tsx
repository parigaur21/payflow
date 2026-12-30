import { useCallback, useEffect, useState } from 'react'
import { api, ApiError, type AdminPayment, type ReconciliationRun } from './api'
import { formatPaise } from './money'

const when = new Intl.DateTimeFormat('en-IN', { day: 'numeric', month: 'short', hour: 'numeric', minute: '2-digit' })
const names = { TOP_UP: 'Top-up', TRANSFER: 'Transfer', REFUND: 'Refund' }

export function AdminPage() {
  const [payments, setPayments] = useState<AdminPayment[] | null>(null)
  const [runs, setRuns] = useState<ReconciliationRun[]>([])
  const [message, setMessage] = useState('')
  const [error, setError] = useState('')
  const [asking, setAsking] = useState<string | null>(null)

  const refresh = useCallback(async () => {
    const [p, r] = await Promise.all([api.adminPayments(), api.reconciliations()])
    setPayments(p)
    setRuns(r)
  }, [])

  async function attempt(work: () => Promise<string>) {
    setError('')
    setMessage('')
    try {
      setMessage(await work())
      await refresh()
    } catch (e) {
      setError((e as ApiError).message)
    }
    setAsking(null)
  }

  useEffect(() => { refresh().catch((e: ApiError) => setError(e.message)) }, [refresh])

  const last = runs[0]
  return (
    <main className="admin">
      <section className="card">
        <h1>Ledger check</h1>
        <p>{!last ? 'No check has run yet.'
          : last.mismatchedAccounts === 0 && last.totalBalancePaise === 0
            ? `All ${last.accountsChecked} accounts matched the ledger on ${when.format(new Date(last.ranAt))}.`
            : `${last.mismatchedAccounts} of ${last.accountsChecked} accounts do not match the ledger. Look into this before anything else.`}</p>
        <button className="main" onClick={() => attempt(async () => { await api.reconcile(); return 'Check finished' })}>Check now</button>
      </section>
      <p role="status">{message}</p>
      {error && <p role="alert" className="error">{error}</p>}
      <section className="card">
        <h2>Latest payments</h2>
        <div className="scroll">
          <table>
            <thead><tr><th>Time</th><th>Type</th><th>From</th><th>To</th><th className="right">Amount</th><th>Refund</th></tr></thead>
            <tbody>
              {payments?.map((p) => (
                <tr key={p.paymentId}>
                  <td>{when.format(new Date(p.createdAt))}</td>
                  <td>{names[p.type]}</td>
                  <td>{p.fromEmail ?? 'PayFlow'}</td>
                  <td>{p.toEmail ?? 'PayFlow'}</td>
                  <td className="right">{formatPaise(p.amountPaise)}</td>
                  <td>
                    {p.refunded ? 'Refunded' : p.type !== 'TRANSFER' ? '' : asking === p.paymentId ? (
                      <>
                        <button className="danger" onClick={() => attempt(async () => { await api.refund(p.paymentId); return `${formatPaise(p.amountPaise)} refunded` })}>Confirm refund</button>
                        <button className="quiet" onClick={() => setAsking(null)}>Keep</button>
                      </>
                    ) : <button className="quiet" onClick={() => setAsking(p.paymentId)}>Refund</button>}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        {payments?.length === 0 && <p>No payments yet.</p>}
      </section>
    </main>
  )
}
