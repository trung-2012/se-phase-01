ALTER TABLE account
    ADD COLUMN email_verified          boolean NOT NULL DEFAULT false,
    ADD COLUMN verification_token      varchar(128),
    ADD COLUMN verification_expires_at timestamptz;

UPDATE account
SET email_verified = true
WHERE role = 'ADMIN';

CREATE INDEX idx_account_verification_token ON account (verification_token)
    WHERE verification_token IS NOT NULL;

CREATE TABLE hold_attempt (
    id          uuid        PRIMARY KEY,
    customer_id uuid        NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    showtime_id uuid        NOT NULL REFERENCES showtime (id) ON DELETE CASCADE,
    created_at  timestamptz NOT NULL
);

CREATE INDEX idx_hold_attempt_customer_time ON hold_attempt (customer_id, created_at DESC);
