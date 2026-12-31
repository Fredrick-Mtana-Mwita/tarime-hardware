import { expect } from '@playwright/test'
import type { Page } from '@playwright/test'
import { createHmac } from 'node:crypto'

/** The six-digit code an authenticator app shows for this base32 key, optionally for a neighbouring 30-second step. */
export function totp(base32: string, stepOffset = 0) {
  let bits = 0, buffer = 0; const bytes: number[] = []
  for (const c of base32) { buffer = (buffer << 5) | 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567'.indexOf(c); bits += 5; if (bits >= 8) { bits -= 8; bytes.push((buffer >> bits) & 255) } }
  const counter = Buffer.alloc(8); counter.writeBigUInt64BE(BigInt(Math.floor(Date.now() / 30000) + stepOffset))
  const hash = createHmac('sha1', Buffer.from(bytes)).update(counter).digest(), offset = hash[19] & 15
  return String((hash.readUInt32BE(offset) & 0x7fffffff) % 1000000).padStart(6, '0')
}

/** Signs in on the staff page. Accounts without an authenticator leave the code empty. */
export async function staffLogin(page: Page, username: string, password: string, code = '', expected = 200) {
  await page.goto('/#/staff/login')
  await page.getByLabel('Staff username', { exact: true }).fill(username)
  await page.getByLabel('Password', { exact: true }).fill(password)
  if (code) await page.getByLabel('Authenticator code', { exact: false }).fill(code)
  const response = page.waitForResponse(r => r.url().endsWith('/api/staff/auth/login') && r.request().method() === 'POST')
  await page.getByRole('button', { name: 'Sign in to staff workspace' }).click()
  expect((await response).status()).toBe(expected)
}

/** The restricted first-sign-in screen: link an authenticator app. Returns the key so the test can sign in again. */
export async function enrolAuthenticator(page: Page): Promise<string> {
  await expect(page.getByRole('heading', { name: 'Set up your authenticator' })).toBeVisible()
  await page.getByRole('button', { name: 'Get my set-up key' }).click()
  await expect(page.getByRole('link', { name: 'Open in my authenticator app' })).toHaveAttribute('href', /^otpauth:\/\/totp\/Tarime%20Hardware:/)
  const key = ((await page.locator('.authenticator-key code').textContent()) || '').replace(/\s+/g, '')
  await page.getByLabel('Six-digit code from the app', { exact: true }).fill(totp(key))
  const response = page.waitForResponse(r => r.url().endsWith('/api/staff/auth/authenticator/verify') && r.request().method() === 'POST')
  await page.getByRole('button', { name: 'Confirm and continue', exact: true }).click()
  expect((await response).status()).toBe(200)
  return key
}
