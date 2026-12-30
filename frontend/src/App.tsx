import { useEffect, useState } from 'react'
import { AdminPage } from './AdminPage'
import { currentSession, saveSession, whenSessionExpires, type Session } from './api'
import { LoginPage } from './LoginPage'
import { WalletPage } from './WalletPage'

export function App() {
  const [session, setSession] = useState<Session | null>(currentSession)
  const [page, setPage] = useState<'wallet' | 'admin'>('wallet')
  const [notice, setNotice] = useState('')

  function change(next: Session | null, message = '') {
    saveSession(next)
    setSession(next)
    setNotice(message)
    setPage('wallet')
  }

  useEffect(() => whenSessionExpires(() => change(null, 'Your login has expired. Log in again.')), [])

  if (!session) return <LoginPage notice={notice} onLogin={(s) => change(s)} />

  return (
    <>
      <header className="top">
        <span className="brand">
          <img src="/icon.svg" alt="" width="28" height="28" /> PayFlow
        </span>
        {session.role === 'ADMIN' && (
          <nav aria-label="Pages">
            <button className="tab" aria-current={page === 'wallet' ? 'page' : undefined} onClick={() => setPage('wallet')}>Wallet</button>
            <button className="tab" aria-current={page === 'admin' ? 'page' : undefined} onClick={() => setPage('admin')}>Admin</button>
          </nav>
        )}
        <span className="who">{session.fullName}</span>
        <button className="quiet" onClick={() => change(null)}>Log out</button>
      </header>
      {page === 'admin' && session.role === 'ADMIN' ? <AdminPage /> : <WalletPage key={session.userId} />}
      <footer>Test money only. PayFlow is a student project, not a bank.</footer>
    </>
  )
}
