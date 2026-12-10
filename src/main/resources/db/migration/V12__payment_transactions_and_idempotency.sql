CREATE TABLE payment_transaction (
    id              uuid         PRIMARY KEY,
    booking_id      uuid         NOT NULL REFERENCES booking (id) ON DELETE CASCADE,
    kind            varchar(10)  NOT NULL CHECK (kind IN ('CHARGE', 'REFUND')),
    idempotency_key varchar(128) NOT NULL,
    amount          bigint       NOT NULL CHECK (amount > 0),
    status          varchar(16)  NOT NULL CHECK (status IN ('SUCCEEDED', 'FAILED')),
    gateway_ref     varchar(128),
    failure_reason  text,
    created_at      timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT uq_payment_tx_idempotency UNIQUE (kind, idempotency_key)
);

CREATE INDEX idx_payment_tx_booking ON payment_transaction (booking_id, created_at DESC);
