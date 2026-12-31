import { afterEach, expect, it, vi } from 'vitest'
import { digitsOnly, groupKey, isAuthenticatorLink } from './authenticatorKey'
import { staffWrite } from './api'
afterEach(() => vi.unstubAllGlobals())
const link = 'otpauth://totp/Tarime%20Hardware:amina.sales?secret=JBSWY3DPEHPK3PXPJBSWY3DPEHPK3PXP&issuer=Tarime%20Hardware&algorithm=SHA1&digits=6&period=30'
it('shows the key in groups of four', () => {
  expect(groupKey('JBSWY3DPEHPK3PXP')).toBe('JBSW Y3DP EHPK 3PXP')
  expect(groupKey('ABCDEF')).toBe('ABCD EF')
})
it('keeps at most six digits from typed or pasted codes', () => {
  expect(digitsOnly('123 456')).toBe('123456')
  expect(digitsOnly('12a3-4567890')).toBe('123456')
  expect(digitsOnly('')).toBe('')
})
it('opens only the exact authenticator link the server generates', () => {
  expect(isAuthenticatorLink(link)).toBe(true)
  expect(isAuthenticatorLink(link.replace('totp', 'hotp'))).toBe(false)
  expect(isAuthenticatorLink(link.replace('Tarime%20Hardware:amina', 'Evil:amina'))).toBe(false)
  expect(isAuthenticatorLink(link + '&extra=1')).toBe(false)
  expect(isAuthenticatorLink('javascript:alert(1)')).toBe(false)
})
it('allows only the enrolment and reset endpoints for authenticator operations', async () => {
  const fetcher = vi.fn().mockResolvedValue(new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 't' })))
  vi.stubGlobal('fetch', fetcher)
  await expect(staffWrite('/api/staff/auth/authenticator/other', {})).rejects.toThrow('Unsupported staff operation')
  await expect(staffWrite('/api/staff/auth/recovery-codes/other', {})).rejects.toThrow('Unsupported staff operation')
  await expect(staffWrite('/api/staff/accounts/not-a-uuid!/reset-authenticator', {})).rejects.toThrow('Unsupported staff operation')
  await expect(staffWrite('/api/staff/accounts/123e4567-e89b-12d3-a456-426614174000/reset-authenticator/x', {})).rejects.toThrow('Unsupported staff operation')
  expect(fetcher).not.toHaveBeenCalled()
})
it('sends enrolment, verification and reset requests with a CSRF token', async () => {
  const fetcher = vi.fn().mockImplementation(() => Promise.resolve(new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 't' }))))
  vi.stubGlobal('fetch', fetcher)
  for (const path of ['/api/staff/auth/authenticator', '/api/staff/auth/authenticator/verify', '/api/staff/auth/recovery-codes', '/api/staff/auth/recovery-codes/confirm', '/api/staff/accounts/123e4567-e89b-12d3-a456-426614174000/reset-authenticator'])
    await staffWrite(path, {})
  const posts = fetcher.mock.calls.filter(call => call[1]?.method === 'POST')
  expect(posts).toHaveLength(5)
  for (const post of posts) expect(post[1]).toMatchObject({ credentials: 'same-origin', headers: { 'X-CSRF-TOKEN': 't' } })
})
