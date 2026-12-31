import { useState } from 'react'
import type { FormEvent } from 'react'
import { staffError, staffWrite } from './api'
import type { Staff } from './api'
import { digitsOnly, groupKey, isAuthenticatorLink } from './authenticatorKey'

interface Enrolment { key: string; uri: string }

/** Second step of a first sign-in: every staff account must link an authenticator app before opening staff tools. */
export function AuthenticatorSetup({ user, onEnrolled, onSignOut }: { user: Staff; onEnrolled: (staff: Staff) => void; onSignOut: () => Promise<void> }) {
  const [enrolment, setEnrolment] = useState<Enrolment | null>(null)
  const [code, setCode] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  async function start() {
    if (busy) return
    setBusy(true); setError(''); setCode('')
    try {
      const next = await staffWrite<Enrolment>('/api/staff/auth/authenticator', {})
      if (!isAuthenticatorLink(next.uri) || !/^[A-Z2-7]{16,64}$/.test(next.key)) throw new Error('Unexpected set-up response')
      setEnrolment(next)
    } catch (problem) { setError(staffError(problem)) } finally { setBusy(false) }
  }
  async function verify(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); if (busy) return
    if (!/^\d{6}$/.test(code)) { setError('Enter the six-digit code shown in your authenticator app.'); return }
    setBusy(true); setError('')
    try { const updated = await staffWrite<Staff>('/api/staff/auth/authenticator/verify', { code }); setCode(''); onEnrolled(updated) }
    catch (problem) { setCode(''); setError(staffError(problem)) } finally { setBusy(false) }
  }
  return <main className="staff-login-shell"><section className="staff-login-card authenticator-setup" aria-labelledby="authenticator-title">
    <p className="eyebrow">Tarime Hardware · Staff</p>
    <h1 id="authenticator-title">Set up your authenticator</h1>
    <p className="commerce-intro">{user.name}, every staff account needs a free authenticator app on your phone (Google Authenticator, Microsoft Authenticator, Authy or similar). You will enter a six-digit code from it each time you sign in.</p>
    {!enrolment ? <>
      <ol className="authenticator-steps"><li>Install an authenticator app on your phone.</li><li>Press <strong>Get my set-up key</strong> below.</li><li>Add the key to the app and type the six-digit code it shows.</li></ol>
      {error && <div className="form-error" role="alert"><p>{error}</p></div>}
      <button className="button primary" type="button" disabled={busy} onClick={() => void start()}>{busy ? 'Preparing…' : 'Get my set-up key'}</button>
    </> : <>
      <ol className="authenticator-steps">
        <li>On your phone, open the link below. If it does not open your app, choose <strong>Enter a setup key</strong> in the app instead.</li>
        <li>Type this key. Account: <strong>{user.username}</strong>, type <strong>time-based</strong>.</li>
      </ol>
      <p className="authenticator-link"><a className="button secondary" href={enrolment.uri}>Open in my authenticator app</a></p>
      <p id="authenticator-key-label" className="authenticator-key-label">Set-up key (keep it private)</p>
      <p className="authenticator-key" aria-labelledby="authenticator-key-label"><code translate="no">{groupKey(enrolment.key)}</code></p>
      <form className="staff-form" onSubmit={event => void verify(event)} aria-label="Confirm authenticator code">
        <label htmlFor="authenticator-code">Six-digit code from the app</label>
        <input id="authenticator-code" name="code" value={code} onChange={event => setCode(digitsOnly(event.target.value))} inputMode="numeric" autoComplete="one-time-code" pattern="[0-9]{6}" maxLength={6} required spellCheck={false} aria-describedby="authenticator-code-help" />
        <small id="authenticator-code-help">Codes change every 30 seconds. If a code is refused, wait for the next one and check that your phone's clock is automatic.</small>
        {error && <div className="form-error" role="alert"><p>{error}</p></div>}
        <button className="button primary" disabled={busy || code.length !== 6}>{busy ? 'Checking…' : 'Confirm and continue'}</button>
      </form>
      <button className="text-link" type="button" disabled={busy} onClick={() => void start()}>Start again with a new key</button>
    </>}
    <button className="text-link authenticator-signout" type="button" onClick={() => void onSignOut()}>Sign out</button>
    <p className="staff-setup-note">Lost your phone later? Ask the Owner to reset your authenticator, then repeat these steps.</p>
  </section></main>
}
