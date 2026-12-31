-- Every staff account, including the Owner, signs in with a password and a six-digit authenticator code.
-- V20 dropped the authenticator columns and the recovery-code table. This puts them back (forward only: V20 is not edited).
-- The old rule "an Owner row must already hold a secret" is deliberately NOT restored: the live Owner and staff
-- have no authenticator yet and enrol at their next sign-in, in a restricted session that can do nothing else.
ALTER TABLE app.staff_accounts
 ADD COLUMN mfa_secret_encrypted TEXT,
 ADD COLUMN mfa_last_step BIGINT NOT NULL DEFAULT -1,
 -- A key that was generated but not yet confirmed with a valid code. It never signs anyone in.
 ADD COLUMN mfa_pending_secret_encrypted TEXT,
 ADD COLUMN mfa_pending_at TIMESTAMPTZ,
 -- Owner only: the ten offline codes were issued and the Owner has not yet confirmed saving them.
 ADD COLUMN mfa_recovery_pending BOOLEAN NOT NULL DEFAULT false,
 ADD CONSTRAINT staff_mfa_pending_pair CHECK((mfa_pending_secret_encrypted IS NULL)=(mfa_pending_at IS NULL)),
 ADD CONSTRAINT staff_mfa_pending_only_when_not_enrolled CHECK(mfa_pending_secret_encrypted IS NULL OR mfa_secret_encrypted IS NULL),
 ADD CONSTRAINT staff_mfa_recovery_pending_owner_only CHECK(NOT mfa_recovery_pending OR (role='OWNER' AND mfa_secret_encrypted IS NOT NULL));
COMMENT ON COLUMN app.staff_accounts.mfa_secret_encrypted IS 'AES-GCM encrypted authenticator key; NULL until the person has enrolled.';
COMMENT ON COLUMN app.staff_accounts.mfa_pending_secret_encrypted IS 'Encrypted authenticator key awaiting a first valid code; never used for sign-in.';
-- One-time recovery codes are never stored in clear text. Only the Owner has them.
CREATE TABLE app.staff_recovery_codes (
 staff_id UUID NOT NULL REFERENCES app.staff_accounts(id),
 code_hash CHAR(64) NOT NULL,
 expires_at TIMESTAMPTZ NOT NULL,
 used_at TIMESTAMPTZ,
 PRIMARY KEY(staff_id,code_hash)
);
-- Ends every staff session that was signed in before this change, so nobody keeps full access without an authenticator.
UPDATE app.staff_accounts SET session_version=session_version+1;
