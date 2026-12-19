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

1. Sign up at neon.com (no card). Create a project; pick the newest Postgres version offered that is 16 or higher.
2. Create a database and a **non-owner application role** if Neon lets you; otherwise use the default role. Do not use a superuser-style role for the app if you can avoid it.
3. Copy the **direct** (non-pooled) connection details. Flyway runs migrations and needs the direct connection.
4. Build the JDBC URL: `jdbc:postgresql://<host>/<database>?sslmode=require`. Keep the user and password separate.

## 2. Generate the staff MFA key (once, privately)

The key is 32 random bytes, base64 encoded. Generate it on your own computer, not in a shared chat or document:

```
# Git Bash or Linux/macOS
head -c 32 /dev/urandom | base64
```

Store it in a password manager. If it is lost or changed, every stored staff authenticator secret becomes unreadable and each staff member must be re-enrolled. The same key must be used wherever the Owner is enrolled (see step 5).

## 3. Create the services (Render)

1. Sign up at render.com (no card). Connect the GitHub account `eddiefad` or `Fredrick-Mtana-Mwita`, whichever owns the repo being deployed.
2. New, then **Blueprint**, pick `Fredrick-Mtana-Mwita/tarime-hardware`, branch `main`. Render reads `render.yaml` and proposes two services: `tarime-api` and `tarime-hardware`.
3. When asked for the secret values of `tarime-api`, type them into Render's form only:
   `FPA_DB_URL`, `FPA_DB_USER`, `FPA_DB_PASSWORD`, `FPA_STAFF_MFA_KEY`.
4. Apply. The first backend build takes several minutes. On first start Flyway creates the schema (migrations V1 to V18). Production does **not** load the sample catalogue.
5. Check the backend address Render assigned. `render.yaml` assumes `https://tarime-api.onrender.com`. If the real address differs (a name clash adds a suffix), edit the `destination` of the `/api/*` rewrite in `render.yaml`, commit, and redeploy the site.
6. Open the static site address. The storefront should load and the catalogue request (`/api/products`) should return JSON, not a Render error page.

Environment variables are never committed. `deploy/production.env.example` lists the names only.

## 4. First checks

- `https://<backend>/actuator/health/readiness` returns `{"status":"UP"}`.
- `https://<site>/api/security/csrf` returns a token and sets a `Secure; HttpOnly; SameSite=Lax` cookie.
- `https://<site>/api/staff/orders` without signing in returns 401.
- `/actuator/env` and other actuator endpoints return 401 (only health is public).

These were checked locally against the packaged jar with the `prod` profile. They have not been run on Render yet.

## 5. Create the first Owner account

**Known gap.** The repository's Owner enrollment tool (`scripts/setup-owner.ps1`, class `OwnerSetup`) accepts only the local development database (`127.0.0.1`, `finishers_dev`). It deliberately refuses any other target. There is no tested path to enroll an Owner directly on a hosted database. Two options:

- **Option A, no code change (fiddly, handles secrets):**
  1. Enroll the Owner on your own computer with `scripts/setup-owner.ps1`. It writes `FPA_STAFF_MFA_KEY` into your private `backend/.env`.
  2. Use **that same key** as `FPA_STAFF_MFA_KEY` on Render (the stored authenticator secret is encrypted with it).
  3. After Render has started once and created the schema, copy only the Owner rows from your local database to Neon:
     `pg_dump --data-only --column-inserts -t app.staff_accounts -t app.staff_recovery_codes <local url>` then run the output in Neon with `psql`.
  4. Delete the dump file. Never commit or share it; it contains the password hash and the encrypted authenticator secret.
- **Option B, recommended:** add a reviewed production enrollment mode to `OwnerSetup` (explicit opt-in, requires `sslmode=require`, never writes secrets to a file), reviewed by Mwita before use. This is security-sensitive code, so it was not changed without review.

Either way, wait for a fresh authenticator code before signing in, and save the ten recovery codes offline.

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
- Neon's free database also sleeps when idle. Free tiers have no managed backups here; use `scripts/backup-db.ps1`.
- Free-tier terms change. Re-read Render's and Neon's current pricing pages before launch.
- For real customers, an always-on plan on both services is safer. That is a paid service and needs the Owner's explicit approval.

## Known risk: client IP and login throttling

Login throttling uses `request.getRemoteAddr()`. Behind Render's proxies this may be the proxy's address, so all customers could share one throttle bucket. Trusting `X-Forwarded-For` can be spoofed unless the proxy sanitises it, so this was not changed. Check behaviour on the real host and decide (for example Tomcat's trusted-proxy handling) before public launch.
