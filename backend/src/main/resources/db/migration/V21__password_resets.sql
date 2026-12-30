-- A forgotten customer password is replaced with a short-lived code that Owner or Sales gives the customer.
-- Only a hash of the code is kept, one per customer, and it is deleted when used.
CREATE TABLE app.customer_password_resets (
 customer_id UUID PRIMARY KEY REFERENCES app.customer_accounts(id),
 code_hash CHAR(64) NOT NULL,
 expires_at TIMESTAMPTZ NOT NULL,
 created_by UUID NOT NULL REFERENCES app.staff_accounts(id)
);
-- Raised by every reset, so sessions that were signed in with the old password stop working.
ALTER TABLE app.customer_accounts ADD COLUMN session_version BIGINT NOT NULL DEFAULT 0;
