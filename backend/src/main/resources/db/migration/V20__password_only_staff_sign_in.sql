-- Staff, including the Owner, sign in with a username and password only.
-- Dropping the column also drops the check that required an authenticator secret for an Owner.
DROP TABLE app.staff_recovery_codes;
ALTER TABLE app.staff_accounts DROP COLUMN mfa_secret_encrypted, DROP COLUMN mfa_last_step;
