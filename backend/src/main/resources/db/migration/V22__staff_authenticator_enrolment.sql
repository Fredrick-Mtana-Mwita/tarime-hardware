-- Every staff account must enrol an authenticator app before it can use staff tools.
-- A key that has been generated but not yet confirmed with a valid code is kept apart from the
-- active secret, so an abandoned enrolment can never sign anyone in and never locks the account out.
-- The Owner constraint (an Owner always has an authenticator) is intentionally left unchanged.
ALTER TABLE app.staff_accounts
 ADD COLUMN mfa_pending_secret_encrypted TEXT,
 ADD COLUMN mfa_pending_at TIMESTAMPTZ,
 ADD CONSTRAINT staff_mfa_pending_pair CHECK((mfa_pending_secret_encrypted IS NULL)=(mfa_pending_at IS NULL)),
 ADD CONSTRAINT staff_mfa_pending_only_when_not_enrolled CHECK(mfa_pending_secret_encrypted IS NULL OR mfa_secret_encrypted IS NULL);
COMMENT ON COLUMN app.staff_accounts.mfa_pending_secret_encrypted IS 'Encrypted authenticator key awaiting a first valid code; never used for sign-in.';
