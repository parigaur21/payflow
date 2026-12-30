import { useRef, useState, type FormEvent } from 'react'
import { api, ApiError } from './api'
import { Field } from './Field'
import { formatPaise, parseRupees } from './money'

type Props = { kind: 'send' | 'add'; onPaid: (message: string) => void }

export function PayForm({ kind, onPaid }: Props) {
  const [error, setError] = useState('')
  const [amountError, setAmountError] = useState('')
  const [busy, setBusy] = useState(false)
  const [round, setRound] = useState(0)
  // The same request keeps its key, so pressing the button again after a lost reply cannot pay twice.
  const attempt = useRef({ request: '', key: '' })

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const data = new FormData(event.currentTarget)
    const amount = parseRupees(String(data.get('amount')))
    setError('')
    setAmountError(amount ? '' : 'Enter an amount such as 250 or 99.50')
    if (!amount) return

    const toEmail = String(data.get('toEmail') ?? '').trim()
    const note = String(data.get('note') ?? '')
    const request = JSON.stringify([kind, toEmail, amount, note])
    if (attempt.current.request !== request) attempt.current = { request, key: crypto.randomUUID() }

    setBusy(true)
    try {
      if (kind === 'send') await api.transfer(attempt.current.key, toEmail, amount, note)
      else await api.topUp(attempt.current.key, amount)
      attempt.current = { request: '', key: '' }
      setRound((n) => n + 1) // a new key gives an empty form
      onPaid(kind === 'send' ? `${formatPaise(amount)} sent to ${toEmail}` : `${formatPaise(amount)} added`)
    } catch (e) {
      setError((e as ApiError).message)
    } finally {
      setBusy(false)
    }
  }

  return (
    <form key={round} className="card" onSubmit={submit}>
      <h2>{kind === 'send' ? 'Send money' : 'Add test money'}</h2>
      {kind === 'send' && <Field label="Receiver's email" name="toEmail" type="email" autoComplete="off" required />}
      <Field label="Amount in rupees" name="amount" inputMode="decimal" autoComplete="off" required error={amountError || undefined}
        hint={kind === 'add' ? 'Up to ₹1,00,000 at a time' : undefined} />
      {kind === 'send' && <Field label="Note (optional)" name="note" maxLength={140} autoComplete="off" />}
      {error && <p role="alert" className="error">{error}</p>}
      <button className="main" disabled={busy}>{busy ? 'Please wait' : kind === 'send' ? 'Send' : 'Add money'}</button>
    </form>
  )
}
