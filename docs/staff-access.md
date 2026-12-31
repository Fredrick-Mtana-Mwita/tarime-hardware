# Staff access and pending-order review

Every staff account, including the Owner, signs in with a **username, a password and a six-digit code from an authenticator app**. No paid identity or messaging service is used: Google Authenticator, Microsoft Authenticator, Authy and similar apps are free.

History: staff authenticators were removed on 24 December 2026 (migration `V20`) and the Owner decided to bring them back for everyone. Migration `V22` restores the storage; V20 is left untouched because it has already been applied to the live database.

## How sign-in works now

| Account state | What the password gives | What it takes to get full access |
| --- | --- | --- |
| No authenticator yet (new staff, an account the Owner reset, **every live account on the day this is deployed**) | A restricted session. It can change a temporary password, set up the authenticator and sign out. Every other staff page and API answers 403. | Change the temporary password if one was issued, set up the authenticator (below). The Owner then also saves ten recovery codes. |
| Authenticator set up | Nothing until the code is also correct. | Username, password and the current six-digit code. A wrong password, a wrong code, a used code and an unknown username all get the same message, and the same sign-in limits apply. |

### First sign-in on any account

1. Install a free authenticator app on your phone.
2. Sign in with your username and password (leave the code empty). Choose your own password first if the Owner gave you a temporary one.
3. Press **Get my set-up key**. Open the link on your phone, or type the key into the app as a *time-based* account.
4. Type the six-digit code the app shows. The key becomes active only when that code is valid and unused. A key that is not confirmed within 15 minutes expires, and an abandoned attempt leaves nothing that can sign anyone in.
5. From then on every sign-in needs the app code. A code works once, so after enrolling wait for the next code to sign in again.

Until the first enrolment is finished, **anyone who knows the password could add their own phone to that account**. After a new account is created, an Owner reset or the first deployment, sign in straight away.

### The Owner's recovery codes

When the **Owner** finishes enrolling, the site shows **ten single-use recovery codes**, once, and the workspace stays closed until the Owner ticks that they were saved. Only hashes are stored. A recovery code replaces the app code at sign-in, together with the password, works once, expires after 365 days and works for the Owner only. Write them on paper or keep them in a password manager, away from the phone. Closing the browser before confirming is safe: the next sign-in (password and app code) shows a new set and the unconfirmed one stops working.

### Lost phone

| Who lost it | What to do |
| --- | --- |
| Sales, Inventory, Delivery | The Owner opens **Staff accounts > Reset authenticator** for that person. They are signed out everywhere, and at their next sign-in (password only) they set up a new authenticator. |
| Owner, still has recovery codes | Sign in with the password and one unused recovery code. It works once. |
| Owner, lost the phone **and** the codes | Run `.\scripts\reset-owner-authenticator.ps1 -Live` (see below), then sign in immediately and enrol again. |

Resetting someone's **password** never removes their authenticator, and an Owner cannot reset their own or another Owner's authenticator from the website.

### The key that protects the secrets

Authenticator secrets are encrypted with `FPA_STAFF_MFA_KEY`: 32 random bytes in base64. In production the server **refuses to start** without a valid key. The production Owner setup shows a new one once; to make one yourself:

```powershell
$bytes = New-Object byte[] 32
[Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
[Convert]::ToBase64String($bytes)
```

Keep a copy in a password manager. Changing or losing it makes every stored authenticator unreadable (everyone sets up again), and a restored backup needs the key it was made with. Locally, `scripts/setup-owner.ps1` adds a key to your ignored `backend/.env` the first time.

### One-time effect on the live site

No live account has an authenticator today. After this version is deployed, and `FPA_STAFF_MFA_KEY` is set in Render **before** the deploy (otherwise the new version will not start and Render keeps the old one running), every staff member and the Owner will see the restricted set-up screen at their next sign-in. All existing staff sessions are ended by the migration. The Owner should sign in first, enrol and save the recovery codes, then give each staff member a time to do the same. Nothing about customers changes.

## First Owner setup

In IntelliJ's Terminal, from the project root:

```powershell
.\scripts\setup-owner.ps1
```

The script packages the current backend, starts/reuses the project-owned PostgreSQL instance, and opens private enrollment. It applies the development migrations and accepts only loopback `finishers_dev` with its dedicated user. It refuses enrollment once any staff account exists. No public bootstrap endpoint, real Owner account or default password is installed by development/tests.

Enter your own name, username and private password. A cancelled setup or mismatched password does not create an Owner.

Restart **Full Stack - local**, then open [staff sign-in](http://127.0.0.1:5173/#/staff/login), also linked in the storefront footer. Normal subsequent startup remains the existing IntelliJ Run configuration.

The setup creates the Owner with a password only. **Sign in right away**: the first sign-in asks for the authenticator app and then shows the ten recovery codes. Until that is done, anyone who knows the password could add their own phone. Use a long password that is used nowhere else, and never share it or the codes through chat, logs, screenshots, Git or Run configurations. Testing uses synthetic accounts in `finishers_test`.

## Forgotten passwords

No email or SMS service is used, so every reset goes through a person or this computer.

| Who forgot | What to do |
| --- | --- |
| Customer | They call the shop. Owner or Sales opens **Customer help**, checks who is calling (call back the number on the account), and creates a code. It works once, for 30 minutes, at **Sign in > Forgot password?** |
| Sales, Inventory, Delivery | The Owner opens **Staff accounts > Reset password** and sets a new temporary password. The staff member chooses their own at the next sign-in. |
| Owner | Run the script below. It asks for the new password twice. The authenticator is kept, so the code is still needed afterwards. |

```powershell
.\scripts\reset-owner-password.ps1 -Live
```

`-Live` changes the hosted Neon database and asks for its connection string privately. Leave it out to change the database on this computer. Whoever has the Neon connection string can reset the Owner password, so keep it private.

### Owner lost the phone and the recovery codes

```powershell
.\scripts\reset-owner-authenticator.ps1 -Live
```

Run it on the shop computer. Like the password reset it asks for the Neon connection string privately (hosted databases always use a verified SSL connection), writes nothing to disk and is audited (`OWNER_AUTHENTICATOR_RESET`). It also asks you to type `RESET AUTHENTICATOR`, then removes the Owner's authenticator and all recovery codes and ends every Owner session. The password is not touched. **Sign in immediately** and enrol again: until you do, anyone who knows the Owner password could add their own phone. Whoever holds the Neon connection string can run it, so keep that string private. If the database has not been updated to V22 yet it stops and changes nothing.

Every reset signs out the old sessions, lifts the sign-in block for that account and is written to the audit log. Customer codes are stored only as hashes. A customer reset gets 10 attempts per phone number and 30 per address every 15 minutes.

## Named accounts and permissions

The Owner creates Sales, Inventory and Delivery accounts and privately gives each staff member their unique username and temporary password. At first sign-in, a restricted session permits only profile/password-change/logout; then, until the authenticator is set up, only the set-up pages. A private password and an authenticator are required before opening staff tools.

The Owner can edit ordinary staff names, roles and active flags. Updates require the current revision. Role changes/disabling invalidate existing sessions on their next request. Password changes rotate session/CSRF state and revoke other sessions. Owner enrollment, promotion and deactivation are protected separately; ordinary role editing cannot create or weaken an Owner.

| Capability | Owner | Sales | Inventory | Delivery |
| --- | --- | --- | --- | --- |
| Own sign-in/password/sign-out | Yes | Yes | Yes | Yes |
| Pending orders and fulfilment contacts | Yes | Yes | Denied | Denied |
| Staff order notices/own read status | Yes | Yes | Denied | Denied |
| Ordinary staff account management | Yes | Denied | Denied | Denied |
| Customer-owned order/profile APIs | Denied in staff session | Denied | Denied | Denied |
| Confirm/adjust/reserve/dispatch/pay/refund | Not exposed yet | Not exposed yet | Not exposed yet | Not exposed yet |

Inventory/Delivery landing pages explain that preparation/assigned-job tools are forthcoming. They neither fetch pending-customer information nor claim there are zero jobs. Tests deny pending-order access for two distinct drivers; assignment-scoped workflow tests remain future work.

Owner/Sales search pending requests by reference/name, filter pickup/delivery and paginate oldest first. List projections omit phone/address/instructions; authorized detail views expose fulfilment contact and immutable requested material snapshots. Opening a request changes no status, price, stock, agreement or financial record.

Order submission saves a staff operational notice in the same transaction as the customer notice, items, order and audit. V5 backfills existing pending requests. Owner/Sales share the event stream; each named staff account has independent, idempotent read state. Latest 50 notices are available, displayed five at a time. External sending remains disabled.

## Security behavior

- Staff and customer principals/roles are distinct. The browser cookie represents one identity at a time; signing in as staff replaces a customer session and vice versa. Guest cart data is preserved.
- HttpOnly/SameSite=Lax cookies, 30-minute inactivity expiry, CSRF checks and production Secure cookies remain. Passwords use the existing salted PBKDF2 encoder.
- Backend filters check active flag, role, password-change state and session revision on requests; application services independently check permissions. Frontend identity refreshes on focus and staff-route changes. Staff secrets and identity are never saved in browser storage.
- Authenticator secrets are AES-GCM encrypted (key `FPA_STAFF_MFA_KEY`, bound to the account), never logged or returned after enrolment, and shown only in the set-up response. A code is accepted only for a newer 30-second step than the last one used. Recovery codes are stored as SHA-256 hashes.
- Database limits allow 30 staff login attempts/IP and 10/normalized username per 15-minute window, 10 password-change attempts/account/window, and 10 set-up, confirmation and recovery-code requests per account per window. Wrong, missing and disabled logins return generic 401. Session handling follows [Spring Security's explicit persistence/rotation guidance](https://docs.spring.io/spring-security/reference/servlet/authentication/session-management.html).

## API

All writes require a fresh CSRF token from `/api/security/csrf`. Unlisted routes remain denied.

| Method/path | Access |
| --- | --- |
| `POST /api/staff/auth/login` | Public with CSRF: username, password and, once enrolled, the six-digit code (or an Owner recovery code) |
| `GET /api/staff/me` | Staff, password-change-only or authenticator-set-up session; safe profile |
| `POST /api/staff/auth/password` | Staff/partial session plus current password |
| `POST /api/staff/auth/authenticator` | Set-up session: creates an unconfirmed key, shown once (`no-store`) |
| `POST /api/staff/auth/authenticator/verify` | Set-up session: a valid unused code activates the key |
| `POST /api/staff/auth/recovery-codes` | Owner set-up session after enrolling: the ten codes, shown once |
| `POST /api/staff/auth/recovery-codes/confirm` | Owner set-up session: "saved"; opens the workspace |
| `POST /api/staff/auth/logout` | Any staff session |
| `POST /api/staff/accounts/{id}/reset-authenticator` | Owner; non-Owner targets only, never yourself; ends their sessions; audited |
| `GET/POST /api/staff/accounts` | Owner only |
| `POST /api/staff/accounts/{id}/password` | Owner; revision and new temporary password |
| `POST /api/staff/customers/reset-code` | Owner/Sales; customer phone, returns a one-time code once |
| `PUT /api/staff/accounts/{id}` | Owner; revision/name/ordinary role/active flag |
| `GET /api/staff/orders?q=&fulfilment=ALL&page=0&size=10` | Owner/Sales; pending requests, page size 1–50 |
| `GET /api/staff/orders/{id}` | Owner/Sales; private request detail |
| `GET /api/staff/notifications` | Owner/Sales; latest 50 operational notices |
| `POST /api/staff/notifications/{id}/read` | Owner/Sales; mark own read state |

## Verification and remaining work

`StaffAuthenticatorIT` checks the restricted session for every role (Owner included), enrolment with valid, wrong, expired and replayed codes, abandoned enrolment, mandatory codes at sign-in with identical failures, throttling, Owner recovery codes (once, Owner only), the Owner's reset (sessions ended, audited, refused for non-Owners, Owner targets and self) and that a staff password reset keeps the authenticator; `StaffSecretVaultGuardTest` proves the production start-up guard. `StaffAccessIT` checks every role, two drivers, public escalation attempts, session/CSRF rotation, temporary-password restrictions, role/deactivation revocation, Owner management, throttles, private projections and independent read state against PostgreSQL.

Optional browser fixtures (accounts with generated authenticator secrets, plus the test-only key to start the isolated backend with) are generated only in guarded `finishers_test`:

```powershell
.\scripts\maven.ps1 verify '-Dfpa.test.browser-fixtures=true'
```

This writes ignored `.local/staff-browser-fixtures.json` after checking both current database/user. Run an isolated backend on 18080 and set `FPA_STAFF_TEST_FIXTURES`, `FPA_BACKEND_PORT=18080` and `FPA_FRONTEND_PORT=15173` for Playwright. Staff browser cases skip without this explicit setup; they never use real Owner credentials. Export fresh fixtures before repeating tests that consume temporary passwords. See [verification](verification.md) for observed results.

This slice provides staff access and read-only review. Confirmation/revisions/customer agreement, atomic reservations, preparation/assigned delivery, finance, production Owner enrollment and release operations remain separate work. No production readiness is claimed from local enrollment tooling.

## Confirmation update — 04 November 2026

Order review now includes branch-aware confirmation for Owner/Sales after recording customer agreement. The earlier read-only limitation is superseded by [branch orders](branch-orders.md). Inventory/Delivery remain excluded from confirmation.

