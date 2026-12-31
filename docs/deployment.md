# Deploying Tarime Hardware (free hosting: Render + Neon)

This is the runbook for putting the full application online with no paid service.
It is a trial and client-demo setup. Read **Limits of free hosting** before taking real orders.

| Part | Where | Why |
| --- | --- | --- |
| Backend (Spring Boot, Java 21) | Render free web service, built from `backend/Dockerfile` | Runs the API |
| Website (React build) | Render free static site | Serves the pages and forwards `/api/*` to the backend, so cookies and CSRF work on one address |
| Database (PostgreSQL) | Neon free project | Render's own free Postgres expires after 30 days, so it is not used |

Files: `backend/Dockerfile`, `render.yaml`, `.dockerignore`, `deploy/production.env.example`, `scripts/backup-db.ps1`.
Related: [launch checklist](launch-checklist.md), [backup and restore](backup-and-restore.md), [GitHub Pages preview](github-pages.md).

No account here asks for a card. If any step asks for a card or a paid plan, stop and get the Owner's approval first (project rule).

## 1. Create the database (Neon)

1. Sign up at neon.com (no card). Create a project; choose AWS Europe (Frankfurt), the same region as `render.yaml`, and Postgres 16, the version of the backup tool on the project PC.
2. Create a database and a **non-owner application role** if Neon lets you; otherwise use the default role. Do not use a superuser-style role for the app if you can avoid it.
3. Press **Connect** and copy the connection string (it starts with `postgresql://`). Keep it private. The next step turns it into the settings Render needs.

## 2. Create the first Owner

Run this in a private terminal on your own computer:

```powershell
.\scripts\setup-production-owner.ps1
```

It asks for the connection string (hidden while you paste it), prepares the empty database, and creates the Owner with a username and password. At the end it shows the exact values to enter in Render:
`FPA_DB_URL`, `FPA_DB_USER` and a new `FPA_STAFF_MFA_KEY`. The database password is the one inside your Neon connection string. **`FPA_STAFF_MFA_KEY` is shown only once**: copy it into a password manager as well as into Render. It encrypts every staff authenticator secret, and the server refuses to start in production without a valid one (32 random bytes, base64).

- It accepts only Neon addresses, checks the server's certificate, uses the direct (non-pooled) address, and writes nothing to disk.
- Choose a long password used nowhere else. The setup creates the Owner with a password only: **the first sign-in forces the authenticator app set-up and shows ten offline recovery codes**. Sign in on the live site immediately after Render is running, because until that first sign-in finishes anyone who knows the Owner password could add their own phone. If the password is forgotten, run `.\scripts\reset-owner-password.ps1 -Live` (the authenticator is kept). If the phone and the recovery codes are both lost, run `.\scripts\reset-owner-authenticator.ps1 -Live`.
- If staff accounts already exist it stops and changes nothing. If the two passwords do not match, no Owner is created; run it again.

## 3. Create the services (Render)

1. Sign up at render.com (no card). Connect the GitHub account `eddiefad` or `Fredrick-Mtana-Mwita`, whichever owns the repo being deployed.
2. New, then **Blueprint**, pick `Fredrick-Mtana-Mwita/tarime-hardware`, branch `main`. Render reads `render.yaml` and proposes two services: `tarime-api` and `tarime-hardware`.
3. When asked for the secret values of `tarime-api`, type them into Render's form only:
   `FPA_DB_URL`, `FPA_DB_USER`, `FPA_DB_PASSWORD` and `FPA_STAFF_MFA_KEY` (the value step 2 showed).
4. Apply. The first backend build takes several minutes. On first start Flyway creates the schema if step 2 has not already done so. Production does **not** load the sample catalogue.
5. Check the backend address Render assigned. `render.yaml` assumes `https://tarime-api.onrender.com`. If the real address differs (a name clash adds a suffix), edit the `destination` of the `/api/*` rewrite in `render.yaml`, commit, and redeploy the site.
6. Open the static site address. The storefront should load and the catalogue request (`/api/products`) should return JSON, not a Render error page.

Environment variables are never committed. `deploy/production.env.example` lists the names only.

### Upgrading a site that is already live

If the shop is already running without authenticators, **add `FPA_STAFF_MFA_KEY` to the `tarime-api` environment in Render first**, then deploy. Make a key with:

```powershell
$bytes = New-Object byte[] 32
[Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
[Convert]::ToBase64String($bytes)
```

Without a valid key the new version refuses to start (the old one keeps running). On the first start Flyway applies `V22`, which ends every staff session. Every staff account then goes through the one-time authenticator set-up described in [staff access](staff-access.md): the Owner signs in first, enrols and saves the recovery codes. No existing account or password changes.

## 4. First checks

- `https://<backend>/actuator/health/readiness` returns `{"status":"UP"}`.
- `https://<site>/api/security/csrf` returns a token and sets a `Secure; HttpOnly; SameSite=Lax` cookie.
- `https://<site>/api/staff/orders` without signing in returns 401.
- Signing in as the Owner with the password only opens just the authenticator set-up screen, never the workspace.
- `/actuator/env` and other actuator endpoints return 401 (only health is public).

The `Production image check` workflow runs these against the real image with Render's free memory and processor limits. They have not been run on Render itself yet.

## 5. Set the login limits for Render

Sign-in attempts are limited per visitor address and per account. Behind Render the backend must be told how many proxies sit in front of it, otherwise all visitors share one limit. This can only be checked on the live site:

1. Find your own public address (search the web for "what is my IP").
2. `render.yaml` starts with `FPA_PROXY_LOG_CHAIN` set to `true`. Try to sign in once **through the live site** with a made-up phone number, then open the `tarime-api` logs and find `Proxy chain`. Only the start of each address is shown.
3. Count the position of your own address **from the right**: last is 1, second from last is 2, and so on.
4. Put that number in `FPA_PROXY_TRUSTED_COUNT` in `render.yaml`, set `FPA_PROXY_LOG_CHAIN` to `false`, commit and redeploy.

Someone calling the backend address directly passes fewer proxies and could invent an address. The separate limit of 10 attempts per account every 15 minutes still stops password guessing.

## 6. Add products

The production database starts with no products. After Owner sign-in at `/#/staff/login`, use the staff catalogue pages to add categories and products. (The sample catalogue in `db/dev` is only for local development.)

## 7. Deploying updates

`autoDeploy` is off on purpose. After a pull request is merged into `main`, open each service in Render and press **Manual Deploy**. Run `docs/launch-checklist.md` after any schema-changing release (new `V*.sql` migration), and take a backup first.

## Rollback

- App only: in Render, open the service, Events, choose the previous deploy, **Rollback**.
- Database: migrations are forward-only. Restore from the latest backup (see [backup and restore](backup-and-restore.md)) into a fresh Neon branch or project, then repoint `FPA_DB_URL`.

## Limits of free hosting

- The free backend sleeps when idle and restarts at times. The first visitor after a quiet period waits for a cold start, and an order being submitted during a restart can fail.
- Render free web services have 512 MB of memory. The Dockerfile caps the Java heap at 60% of container memory and uses the serial collector to fit.
- Do not use a "keep awake" service: it also keeps the database awake and can use up Neon's monthly compute allowance.
- Product photos are stored in the database, so they survive restarts and are part of every backup. They count towards Neon's storage limit.
- Neon's free database also sleeps when idle. Free tiers have no managed backups here; use `scripts/backup-db.ps1`.
- Free-tier terms change. Re-read Render's and Neon's current pricing pages before launch.
- For real customers, an always-on plan on both services is safer. That is a paid service and needs the Owner's explicit approval.
