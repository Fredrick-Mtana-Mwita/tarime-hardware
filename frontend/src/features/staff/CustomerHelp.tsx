import { useState } from 'react'
import type { FormEvent } from 'react'
import { staffError, staffWrite } from './api'

interface IssuedReset { name: string; phone: string; code: string; expiresAt: string }
/** Owner and Sales give a one-time code to a customer who forgot their password. */
export function CustomerHelp() {
  const [busy, setBusy] = useState(false), [error, setError] = useState('')
  const [issued, setIssued] = useState<IssuedReset | null>(null)
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); if (busy) return
    const form = event.currentTarget, phone = new FormData(form).get('phone')
    setBusy(true); setError(''); setIssued(null)
    try { setIssued(await staffWrite<IssuedReset>('/api/staff/customers/reset-code', { phone })); form.reset() }
    catch (problem) { setError(staffError(problem)) } finally { setBusy(false) }
  }
  return <><p className="eyebrow">Customer help</p><h1>Customer forgot password</h1><p className="commerce-intro">Create a code that lets a customer choose a new password.</p>
    <div className="staff-review-note"><strong>Check who is asking first.</strong> Call the customer back on the phone number in their account, or see them in the shop. Anyone with this code can open the account.</div>
    <section className="commerce-panel staff-create"><h2>Create a reset code</h2><form className="staff-form" onSubmit={event => void submit(event)} aria-label="Create a reset code"><label htmlFor="help-phone">Customer phone number</label><input id="help-phone" name="phone" type="tel" required maxLength={40} autoComplete="off" placeholder="0712 345 678" /><small>The number the customer registered with.</small>{error && <p className="form-error" role="alert">{error}</p>}<button className="button primary" disabled={busy}>{busy ? 'Creating…' : 'Create reset code'}</button></form>
      {issued && <div className="staff-success reset-issued" role="status"><p>Code for <strong>{issued.name}</strong> ({issued.phone})</p><p className="reset-code">{issued.code}</p><p>It works once, until {new Intl.DateTimeFormat('en-TZ', { timeStyle: 'short' }).format(new Date(issued.expiresAt))}. The customer opens <strong>Sign in</strong>, then <strong>Forgot password?</strong>, and enters it. A new code replaces this one.</p></div>}</section></>
}
