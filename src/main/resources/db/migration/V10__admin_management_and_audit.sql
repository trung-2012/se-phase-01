ALTER TABLE account
    ADD COLUMN enabled boolean NOT NULL DEFAULT true;

CREATE TABLE audit_log (
    id          uuid         PRIMARY KEY,
    actor_id    uuid         REFERENCES account (id),
    action      varchar(64)  NOT NULL,
    target_type varchar(64)  NOT NULL,
    target_id   uuid,
    details     text,
    occurred_at timestamptz  NOT NULL DEFAULT now()
);

CREATE INDEX idx_audit_log_occurred_at ON audit_log (occurred_at DESC);
CREATE INDEX idx_audit_log_actor_id ON audit_log (actor_id);
