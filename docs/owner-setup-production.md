# Create the first Owner account on the hosted database

This is the production counterpart of the local `scripts/setup-owner.ps1` (see [staff access](staff-access.md)). The local tool is unchanged and still accepts only the project's own development database.

## Before you start

- The hosted PostgreSQL database (for example a free Neon project) exists and you have its JDBC URL, user and password.
- You hold the `FPA_STAFF_MFA_KEY` the live backend is (or will be) configured with: base64 of exactly 32 bytes. Production setup never generates one, because it must be the very key the live app uses to decrypt the Owner's authenticator secret. If you do not have one yet, create it once, store it in a password manager and put the same value on the hosting service.
- A free authenticator app, and a private place to keep ten offline recovery codes.

## Run it (Windows PowerShell, from the project root)

```powershell
.\scripts\setup-owner-production.ps1
```

The script builds the backend jar if it is missing, asks for the database URL, user, password and MFA key (password and key are hidden), passes them to the Java process as environment variables only, runs `java -jar ... --setup-owner --production` and then clears them. Secrets are never written to a file or placed on a command line. Equivalent manual form: set `FPA_DB_URL`, `FPA_DB_USER`, `FPA_DB_PASSWORD`, `FPA_STAFF_MFA_KEY` in the same terminal and run `java -jar backend/target/finishers-backend-0.1.0-SNAPSHOT.jar --setup-owner --production`.

## What it enforces

- Interactive terminal only; all four variables are required (a missing one is named, never its value). No `.env` or other file is read or written.
- URL form `jdbc:postgresql://host[:port]/database[?options]`, without credentials in it. Unless the host is `127.0.0.1`, `localhost` or `::1` the options must include `sslmode=require`, `sslmode=verify-ca` or `sslmode=verify-full` (`disable`, `prefer`, `allow` or none are refused). Example: `jdbc:postgresql://ep-example.neon.tech/neondb?sslmode=require`.
- It prints the host and database name and you must type the database name exactly; anything else cancels with nothing changed.
- Flyway applies only the real migrations (`classpath:db/migration`). The development sample catalogue is never applied, and Flyway clean stays disabled.
- Account creation is the same code as local setup: one transaction under a lock, refused if any staff account exists, validated name/username, password of 12-128 characters entered twice, authenticator code verified before saving, ten single-use recovery codes shown once, you type `SAVED`, audit event recorded, rollback on any failure.

## After it succeeds

On the hosting service set:

- `FPA_STAFF_MFA_KEY` - identical to the key used above (otherwise Owner sign-in fails with the "security setup is unavailable" message).
- `FPA_STAFF_RECOVERY_ENABLED=true` - the backend defaults it to `false`, and while false the recovery codes are rejected at sign-in.

Restart the service, then sign in at `https://<your site>/#/staff/login`, waiting for the next authenticator code. Re-running setup later is refused because an account exists; existing accounts are preserved.
