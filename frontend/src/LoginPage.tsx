import { useState, type FormEvent } from 'react'
import { api, ApiError, type Session } from './api'
import { Field } from './Field'

export function LoginPage({ notice, onLogin }: { notice: string; onLogin: (session: Session) => void }) {
  const [creating, setCreating] = useState(false)
  const [error, setError] = useState<ApiError | null>(null)
  const [busy, setBusy] = useState(false)

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    const value = (name: string) => String(form.get(name) ?? '')
    setBusy(true)
    setError(null)
    try {
      onLogin(creating
        ? await api.register(value('email'), value('password'), value('fullName'))
        : await api.login(value('email'), value('password')))
    } catch (e) {
      setError(e as ApiError)
      setBusy(false)
    }
  }

  const fields = error?.fields ?? {}
  return (
    <main className="login">
      <section>
        <p className="brand"><img src="/icon.svg" alt="" width="36" height="36" /> PayFlow</p>
        <h1>Send money once. Exactly once.</h1>
        <p>A demo wallet where every rupee is recorded twice, and pressing the button again never pays again.</p>
      </section>
      <form className="card" onSubmit={submit}>
        <h2>{creating ? 'Create your wallet' : 'Log in'}</h2>
        {notice && !error && <p role="status">{notice}</p>}
        {creating && <Field label="Full name" name="fullName" autoComplete="name" required maxLength={100} error={fields.fullName} />}
        <Field label="Email" name="email" type="email" autoComplete="email" required error={fields.email} />
        <Field label="Password" name="password" type="password" required minLength={creating ? 8 : undefined}
          autoComplete={creating ? 'new-password' : 'current-password'} error={fields.password}
          hint={creating ? 'At least 8 characters. Do not reuse a real password.' : undefined} />
        {error && <p role="alert" className="error">{error.message}</p>}
        <button className="main" disabled={busy}>{busy ? 'Please wait' : creating ? 'Create wallet' : 'Log in'}</button>
        <button type="button" className="quiet" onClick={() => { setCreating(!creating); setError(null) }}>
          {creating ? 'I already have a wallet' : 'Create a new wallet'}
        </button>
      </form>
    </main>
  )
}
