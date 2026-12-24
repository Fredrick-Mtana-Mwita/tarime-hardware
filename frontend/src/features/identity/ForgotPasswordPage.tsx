import { useState } from 'react'
import type { FormEvent } from 'react'
import { PreviewFields } from '../../preview/PreviewFields'
import { ApiError } from '../../shared/api/http'
import { contactReady, telLink, whatsappLink } from '../../shared/contact'
import { useT } from '../../shared/i18n'
import { shopSettings } from '../../shared/shopSettings'
import { authError, authPost } from './api'
import { useAuth } from './useAuth'

/** The shop checks who is asking and gives a one-time code, so no paid SMS or email service is needed. */
export function ForgotPasswordPage() { const t = useT();
  const { signIn } = useAuth()
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [visible, setVisible] = useState(false)
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); if (busy) return
    const form = new FormData(event.currentTarget)
    const phone = String(form.get('phone') || ''), newPassword = String(form.get('newPassword') || '')
    setBusy(true); setError('')
    try {
      await authPost('/api/auth/password-reset', { phone, code: String(form.get('code') || '').trim(), newPassword })
      // The new password is already saved. If signing in fails now, the sign-in page takes over.
      try { await signIn(phone, newPassword); window.location.hash = '#/account' } catch { window.location.hash = '#/login' }
    } catch (problem) {
      setError(problem instanceof ApiError && problem.status === 400 ? 'The phone number or reset code is incorrect, or the code has expired.' : authError(problem))
    } finally { setBusy(false) }
  }
  return <div className="container auth-page">
    <section className="auth-card" aria-label={t('Forgot password')}>
      <div className="auth-form-slot"><div className="auth-form"><p className="eyebrow">{t('Tarime Hardware')}</p><h1>{t('Choose a new password')}</h1><p>{t('Enter the reset code the shop gave you.')}</p>
        <form onSubmit={event => void submit(event)} aria-label={t('Choose a new password')}><PreviewFields>
          <label htmlFor="reset-phone">{t('Phone number')}</label><input id="reset-phone" name="phone" type="tel" autoComplete="tel" required maxLength={40} placeholder={t('e.g. 0712 345 678')} />
          <label htmlFor="reset-code">{t('Reset code')}</label><input id="reset-code" name="code" autoComplete="one-time-code" autoCapitalize="characters" spellCheck={false} required maxLength={20} placeholder="XXXX-XXXX" />
          <label htmlFor="reset-password">{t('New password')}</label><div className="password-input"><input id="reset-password" name="newPassword" type={visible ? 'text' : 'password'} autoComplete="new-password" required minLength={12} maxLength={128} aria-describedby="reset-password-hint" /><button type="button" onClick={() => setVisible(!visible)} aria-label={visible ? t('Hide password') : t('Show password')}>{visible ? t('Hide') : t('Show')}</button></div>
          <small id="reset-password-hint">{t('Use 12 to 128 characters. A memorable passphrase works well.')}</small>
          {error && <p role="alert" className="form-error">{t(error)}</p>}
          <button className="button primary auth-submit" type="submit" disabled={busy}>{busy ? t('Saving…') : t('Save new password')}</button>
        </PreviewFields></form><div className="auth-secondary-links"><a className="back-shopping" href="#/login">{t('← Back to sign in')}</a></div>
      </div></div>
      <aside className="auth-welcome">
        <p className="eyebrow">{t('Forgot your password?')}</p>
        <h2>{t('Ask the shop for a code')}</h2>
        <p>{t('Call us from the phone number on your account. We will check it is you and give you a code that works once, for 30 minutes.')}</p>
        <ul className="reset-contacts">{shopSettings.contact.phones.map(phone => <li key={phone}><a href={telLink(phone)}>{phone}</a></li>)}
          {contactReady() && <li><a href={whatsappLink(shopSettings.contact.whatsapp, t('Hello Tarime Hardware, I forgot my password. Please help me with a reset code.'))} target="_blank" rel="noopener noreferrer">WhatsApp</a></li>}</ul>
      </aside>
    </section>
  </div>
}
