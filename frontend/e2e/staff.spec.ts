import { expect, test } from '@playwright/test'
import type { Page } from '@playwright/test'
import { readFileSync, existsSync } from 'node:fs'
import { randomUUID } from 'node:crypto'
import { enrolAuthenticator, staffLogin, totp } from './staffAuth'

const file = process.env.FPA_STAFF_TEST_FIXTURES || ''
const enabled = !!file && existsSync(file) && process.env.FPA_BACKEND_PORT === '18080' && process.env.FPA_FRONTEND_PORT === '15173'
const fixtures = enabled ? JSON.parse(readFileSync(file, 'utf8')) as { owner: string; ownerSecret: string; ownerNew: string; sales: string; inventory: string; inventorySecret: string; delivery: string; deliverySecret: string; password: string; orderId: string; contactName: string } : null
test.skip(!enabled, 'Staff journeys require explicitly configured isolated test fixtures; never use real staff credentials.')
const privatePassword = 'My private browser staff passphrase 2026!'
async function login(page: Page, username: string, password: string, code = '') { await staffLogin(page, username, password, code) }
// A new account changes its temporary password, then links an authenticator app. Returns the app key so the test can sign in again.
async function changePassword(page: Page, current: string): Promise<string> {
  await expect(page.getByRole('heading', { name: 'Choose your private password' })).toBeVisible()
  await page.getByLabel('Current password', { exact: true }).fill(current)
  await page.getByLabel('New password', { exact: true }).fill(privatePassword)
  await page.getByLabel('Repeat new password', { exact: true }).fill(privatePassword)
  const response = page.waitForResponse(r => r.url().endsWith('/api/staff/auth/password') && r.request().method() === 'POST')
  await page.getByRole('button', { name: 'Save private password', exact: true }).click()
  expect((await response).status()).toBe(200)
  const key = await enrolAuthenticator(page)
  await expect(page.getByRole('heading', { name: 'Welcome to your workspace.', exact: true })).toBeVisible()
  await page.getByRole('link', { name: 'Pending requests', exact: true }).click()
  return key
}

test('Owner reviews requests, creates named staff and revokes a signed-in role without exposing stock actions', async ({ page, browser }, info) => {
  test.setTimeout(90000)
  const f = fixtures!
  await login(page, f.owner, f.password, totp(f.ownerSecret))
  await expect(page.getByRole('heading', { name: 'Welcome to your workspace.' })).toBeVisible()
  await expect(page.locator('.workspace-stats')).toBeVisible()
  for (const width of [1440, 320]) {
    await page.setViewportSize({ width, height: 900 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    await page.screenshot({ path: info.outputPath(`overview-${width}.png`), fullPage: true })
  }
  await page.setViewportSize({ width: 1440, height: 900 })
  await page.getByRole('link', { name: 'Pending requests', exact: true }).click()
  await page.getByLabel('Find a request', { exact: true }).fill(f.contactName)
  await page.getByRole('button', { name: 'Apply filters' }).click()
  await expect(page.locator('.staff-request-list article')).toHaveCount(1)
  await page.screenshot({ path: info.outputPath('staff-pending-desktop.png'), fullPage: true })
  await page.getByRole('link', { name: 'Review request', exact: true }).click()
  await expect(page.getByRole('heading', { name: 'Request details', exact: true })).toBeVisible()
  await expect(page.locator('.contact-details')).toContainText('Private test address')
  await expect(page.getByRole('button', { name: /dispatch/i })).toHaveCount(0)
  await page.screenshot({ path: info.outputPath('staff-review-desktop.png'), fullPage: true })
  await page.getByRole('link', { name: 'Staff accounts', exact: true }).click()
  const username = 'browser-' + randomUUID()
  await page.getByLabel('Full name', { exact: true }).fill('Browser Named Sales')
  await page.getByLabel('Username', { exact: true }).fill(username)
  await page.getByLabel('Temporary password', { exact: true }).fill(f.password)
  const created = page.waitForResponse(r => r.url().endsWith('/api/staff/accounts') && r.request().method() === 'POST')
  await page.getByRole('button', { name: 'Create staff account', exact: true }).click()
  expect((await created).status()).toBe(201)
  await expect(page.locator('.staff-success')).toContainText('Staff account created')
  await page.getByLabel('Find staff by name or username').fill(username)
  const account = page.locator('.staff-account').filter({ hasText: username })
  await expect(account).toHaveCount(1)
  const context = await browser.newContext(), other = await context.newPage()
  await login(other, username, f.password)
  const otherKey = await changePassword(other, f.password)
  // Password changes alter the revision; refresh the Owner's current account projection first.
  await page.reload()
  await page.getByLabel('Find staff by name or username').fill(username)
  await account.getByRole('combobox', { name: 'Role', exact: true }).selectOption('DELIVERY')
  const changed = page.waitForResponse(r => r.url().includes('/api/staff/accounts/') && r.request().method() === 'PUT')
  await account.getByRole('button', { name: 'Save access', exact: true }).click()
  expect((await changed).status()).toBe(200)
  expect((await other.request.get('/api/staff/orders')).status()).toBe(401)
  // The enrolment code was used in the current 30-second step, so sign in with the next step's code.
  await login(other, username, privatePassword, totp(otherKey, 1))
  await expect(other.getByRole('heading', { name: 'Welcome to your workspace.' })).toBeVisible()
  expect((await other.request.get('/api/staff/orders')).status()).toBe(403)
  // Lost phone: the Owner resets this person's authenticator. They are signed out, and the password alone now opens only the set-up screen.
  await account.getByRole('button', { name: 'Reset authenticator', exact: true }).click()
  const authenticatorReset = page.waitForResponse(r => r.url().endsWith('/reset-authenticator') && r.request().method() === 'POST')
  await account.getByRole('button', { name: 'Yes, reset authenticator', exact: true }).click()
  expect((await authenticatorReset).status()).toBe(200)
  expect((await other.request.get('/api/staff/me')).status()).toBe(401)
  await login(other, username, privatePassword)
  await expect(other.getByRole('heading', { name: 'Set up your authenticator' })).toBeVisible()
  expect((await other.request.get('/api/staff/orders')).status()).toBe(403)
  await account.getByLabel('Active account', { exact: true }).uncheck()
  const disabled = page.waitForResponse(r => r.url().includes('/api/staff/accounts/') && r.request().method() === 'PUT')
  await account.getByRole('button', { name: 'Save access', exact: true }).click()
  expect((await disabled).status()).toBe(200)
  expect((await other.request.get('/api/staff/me')).status()).toBe(401)
  await context.close()
})

test('Sales changes a temporary password and reviews only pending requests on a phone', async ({ page }, info) => {
  const f = fixtures!
  await page.setViewportSize({ width: 390, height: 844 })
  await login(page, f.sales, f.password)
  await changePassword(page, f.password)
  await expect(page.getByRole('link', { name: 'Staff accounts', exact: true })).toHaveCount(0)
  expect((await page.request.get('/api/staff/accounts')).status()).toBe(403)
  await page.getByLabel('Find a request', { exact: true }).fill(f.contactName)
  await page.getByRole('button', { name: 'Apply filters' }).click()
  await expect(page.locator('.staff-request-list article')).toHaveCount(1)
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  await page.evaluate(() => window.scrollTo(0, 0))
  await page.screenshot({ path: info.outputPath('staff-pending-mobile.png'), fullPage: true })
  await page.getByRole('link', { name: 'Review request', exact: true }).click()
  await expect(page.locator('.contact-details')).toContainText('Private test address')
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
})

test('Inventory and Delivery do not request or reveal customer order data', async ({ page }) => {
  const f = fixtures!
  for (const [username, secret] of [[f.inventory, f.inventorySecret], [f.delivery, f.deliverySecret]]) {
    // inventory.spec.ts may have used the current step for this Inventory account, and a code is accepted only once.
    await login(page, username, f.password, totp(secret, 1))
    await expect(page.getByRole('heading', { name: 'Welcome to your workspace.' })).toBeVisible()
    await expect(page.getByRole('link', { name: 'Pending requests', exact: true })).toHaveCount(0)
    expect((await page.request.get('/api/staff/orders/' + f.orderId)).status()).toBe(403)
    expect((await page.request.get('/api/staff/notifications')).status()).toBe(403)
    await page.goto('/#/staff/orders/' + f.orderId)
    await expect(page.getByRole('alert')).toContainText('Your role cannot access')
    await expect(page.getByText('Private test address', { exact: true })).toHaveCount(0)
    await page.getByRole('button', { name: 'Sign out', exact: true }).click()
    await expect(page.getByRole('heading', { name: 'Staff sign-in', exact: true })).toBeVisible()
  }
})

test('staff login network failures retain a retryable form without a fake session', async ({ page }) => {
  await page.goto('/#/staff/login')
  await page.route('**/api/staff/auth/login', route => route.abort())
  await page.getByLabel('Staff username', { exact: true }).fill('unknown-staff')
  await page.getByLabel('Password', { exact: true }).fill('A sample invalid password')
  await page.getByRole('button', { name: 'Sign in to staff workspace' }).click()
  await expect(page.getByRole('alert')).toContainText('could not reach the staff service')
  await expect(page.getByRole('heading', { name: 'Staff sign-in', exact: true })).toBeVisible()
  await expect(page.getByRole('button', { name: 'Sign in to staff workspace' })).toBeEnabled()
  expect(await page.evaluate(() => ({ ...localStorage }))).toEqual({})
})

test('a customer who forgot their password gets a code from the Owner and staff passwords can be reset', async ({ page, browser }, info) => {
  test.setTimeout(90000)
  const f = fixtures!, phone = '+2557' + Math.floor(Math.random() * 100000000).toString().padStart(8, '0'), changed = 'My replacement customer passphrase 2026!'
  const context = await browser.newContext(), customer = await context.newPage()
  await customer.goto('/#/register')
  await customer.getByLabel('Full name', { exact: true }).fill('Neema Forgetful')
  await customer.getByLabel('Phone number', { exact: true }).fill(phone)
  await customer.getByLabel('Password', { exact: true }).fill(f.password)
  await customer.getByRole('button', { name: 'Create account', exact: true }).click()
  await expect(customer.getByRole('heading', { name: 'Welcome, Neema Forgetful' })).toBeVisible()
  await customer.getByRole('button', { name: 'Sign out', exact: true }).click()
  await customer.getByRole('link', { name: 'Forgot password?' }).click()
  await expect(customer.getByRole('heading', { name: 'Choose a new password' })).toBeVisible()
  for (const width of [1280, 320]) {
    await customer.setViewportSize({ width, height: 850 })
    expect(await customer.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    await customer.screenshot({ path: info.outputPath(`forgot-${width}.png`), fullPage: true, animations: 'disabled' })
  }
  await customer.getByLabel('Phone number', { exact: true }).fill(phone)
  await customer.getByLabel('New password', { exact: true }).fill(changed)
  await customer.getByLabel('Reset code', { exact: true }).fill('AAAA-AAAA')
  await customer.getByRole('button', { name: 'Save new password' }).click()
  await expect(customer.getByRole('alert')).toContainText('reset code is incorrect')
  // A code can be used once per account: the first journey signed this Owner in during the current step, so use the next step's code.
  await login(page, f.owner, f.password, totp(f.ownerSecret, 1))
  await page.getByRole('link', { name: 'Customer help', exact: true }).click()
  await page.getByLabel('Customer phone number', { exact: true }).fill(phone)
  await page.getByRole('button', { name: 'Create reset code' }).click()
  await expect(page.locator('.reset-issued')).toContainText('Neema Forgetful')
  const code = await page.locator('.reset-code').innerText()
  await page.screenshot({ path: info.outputPath('customer-help.png'), fullPage: true, animations: 'disabled' })
  await customer.getByLabel('Reset code', { exact: true }).fill(code.toLowerCase())
  await customer.getByRole('button', { name: 'Save new password' }).click()
  await expect(customer.getByRole('heading', { name: 'Welcome, Neema Forgetful' })).toBeVisible()
  await context.close()
  // The Owner replaces a forgotten staff password. Repeated runs leave hundreds of staff in the test database, so draw only this one.
  const username = 'forgot-' + randomUUID()
  await page.route('**/api/staff/accounts', async route => {
    if (route.request().method() !== 'GET') return route.continue()
    const response = await route.fetch(), accounts = await response.json() as { profile: { username: string } }[]
    await route.fulfill({ response, json: accounts.filter(account => account.profile.username === username) })
  })
  await page.getByRole('link', { name: 'Staff accounts', exact: true }).click()
  await page.getByLabel('Full name', { exact: true }).fill('Forgetful Stock')
  await page.getByLabel('Username', { exact: true }).fill(username)
  await page.getByLabel('Role', { exact: true }).first().selectOption('INVENTORY')
  await page.getByLabel('Temporary password', { exact: true }).fill(f.password)
  await page.getByRole('button', { name: 'Create staff account', exact: true }).click()
  await expect(page.locator('.staff-success')).toContainText('Staff account created')
  await page.getByLabel('Find staff by name or username').fill(username)
  const account = page.locator('.staff-account').filter({ hasText: username })
  await account.getByText('Reset password', { exact: true }).click()
  await account.getByLabel('New temporary password', { exact: true }).fill('A new temporary passphrase 2026!')
  await account.screenshot({ path: info.outputPath('staff-reset.png'), animations: 'disabled' })
  await account.getByRole('button', { name: 'Set temporary password' }).click()
  await expect(page.getByText('Temporary password set for Forgetful Stock', { exact: false })).toBeVisible()
  const other = await browser.newContext(), staffPage = await other.newPage()
  await staffPage.goto('/#/staff/login')
  await staffPage.getByText('Forgot password?', { exact: true }).click()
  await expect(staffPage.getByText('ask the Owner for a new temporary password', { exact: false })).toBeVisible()
  await staffPage.screenshot({ path: info.outputPath('staff-login-forgot.png'), animations: 'disabled' })
  await login(staffPage, username, 'A new temporary passphrase 2026!')
  await expect(staffPage.getByRole('heading', { name: 'Choose your private password' })).toBeVisible()
  await other.close()
})

test('the Owner links an authenticator at the first sign-in, saves recovery codes once, and a recovery code works only once', async ({ page, browser }, info) => {
  test.setTimeout(120000)
  const f = fixtures!
  await login(page, f.ownerNew, f.password)
  // Password alone gives only the set-up screens: no workspace, and the server refuses everything else.
  expect((await page.request.get('/api/staff/accounts')).status()).toBe(403)
  expect((await page.request.get('/api/staff/orders')).status()).toBe(403)
  await page.screenshot({ path: info.outputPath('owner-setup-authenticator.png'), fullPage: true, animations: 'disabled' })
  const key = await enrolAuthenticator(page)
  await expect(page.getByRole('heading', { name: 'Save your recovery codes' })).toBeVisible()
  expect((await page.request.get('/api/staff/accounts')).status()).toBe(403)
  const finish = page.getByRole('button', { name: 'Finish and open the workspace' })
  await expect(finish).toHaveCount(0)
  await page.getByRole('button', { name: 'Show my recovery codes' }).click()
  await expect(page.locator('.recovery-codes code')).toHaveCount(10)
  const codes = await page.locator('.recovery-codes code').allTextContents()
  expect(codes).toHaveLength(10)
  for (const code of codes) expect(code).toMatch(/^[A-Z2-7]{8}(-[A-Z2-7]{8}){3}$/)
  await expect(finish).toBeDisabled()
  await page.screenshot({ path: info.outputPath('owner-recovery-codes.png'), fullPage: true, animations: 'disabled' })
  await page.getByLabel('I have saved all ten codes in a safe place').check()
  const confirmed = page.waitForResponse(r => r.url().endsWith('/api/staff/auth/recovery-codes/confirm') && r.request().method() === 'POST')
  await finish.click()
  expect((await confirmed).status()).toBe(200)
  await expect(page.getByRole('heading', { name: 'Welcome to your workspace.' })).toBeVisible()
  expect((await page.request.get('/api/staff/accounts')).status()).toBe(200)
  // The codes are never shown again.
  expect((await page.request.post('/api/staff/auth/recovery-codes', { data: {} })).status()).toBeGreaterThanOrEqual(400)
  await page.getByRole('button', { name: 'Sign out', exact: true }).click()
  // Sign in again with the app code (the next step: the enrolment code is spent).
  await login(page, f.ownerNew, f.password, totp(key, 1))
  await expect(page.getByRole('heading', { name: 'Welcome to your workspace.' })).toBeVisible()
  await page.getByRole('button', { name: 'Sign out', exact: true }).click()
  // Lost phone: a recovery code with the password. It works once.
  const second = await browser.newContext(), recovered = await second.newPage()
  await login(recovered, f.ownerNew, f.password, codes[0])
  await expect(recovered.getByRole('heading', { name: 'Welcome to your workspace.' })).toBeVisible()
  await second.close()
  const third = await browser.newContext(), reused = await third.newPage()
  await staffLogin(reused, f.ownerNew, f.password, codes[0], 401)
  await expect(reused.getByRole('alert')).toContainText('Staff sign-in details are incorrect')
  await staffLogin(reused, f.ownerNew, 'not the password', totp(key, 1), 401)
  await expect(reused.getByRole('alert')).toContainText('Staff sign-in details are incorrect')
  await third.close()
})
