# Backup and restore

Free hosting gives no managed backups. Take your own, before every release and at least weekly while the shop is live.

## Back up

`scripts/backup-db.ps1` runs `pg_dump` and writes a timestamped file **outside the repository** (default `%USERPROFILE%\TarimeBackups`).

1. In Neon, copy the **direct** connection string in `postgresql://user:password@host/db?sslmode=require` form.
2. In a PowerShell window, set it for this session only (do not save it in a file):
   `$env:FPA_BACKUP_DB_URL = '<paste connection string>'`
3. Run `.\scripts\backup-db.ps1`.
4. Copy the backup to a second place (another computer or private cloud drive). A backup only on the same PC is not a backup.

The dump contains customer and staff data, password hashes and encrypted authenticator secrets. Keep it private, never commit it, and delete old copies you no longer need.

`pg_dump` must be the same version as the server or newer. Neon's current server version is shown in its dashboard.

## Restore (into a new, empty database)

1. Create a new Neon project or branch and copy its direct connection string.
2. `pg_restore --no-owner --dbname "<new connection string>" <backup file>` (the script writes custom-format dumps).
3. Set `FPA_DB_URL`, `FPA_DB_USER` and `FPA_DB_PASSWORD` on the Render backend to the new database and redeploy.
4. Keep the same `FPA_STAFF_MFA_KEY`. A different key makes stored authenticator secrets unreadable, and everyone would have to set up their authenticator again (the Owner with `scripts/reset-owner-authenticator.ps1`).

## Practise once before launch

Restore a recent backup into a scratch Neon project and confirm the shop opens, an order can be viewed, and the Owner can sign in. An untested backup is a guess.
