-- A replay returns the stored payment, so a copy of the response is not needed.
ALTER TABLE idempotency_keys DROP COLUMN response_status, DROP COLUMN response_body;

-- Written in the same transaction as the payment, so an event is never lost.
CREATE TABLE outbox_events (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    payment_id      UUID        NOT NULL REFERENCES payments (id),
    payload         JSONB       NOT NULL,
    attempts        INT         NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    sent_at         TIMESTAMPTZ,
    dead_at         TIMESTAMPTZ,
    last_error      VARCHAR(500),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_outbox_waiting ON outbox_events (next_attempt_at) WHERE sent_at IS NULL AND dead_at IS NULL;

CREATE TABLE notifications (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id    UUID         NOT NULL REFERENCES users (id),
    payment_id UUID         NOT NULL REFERENCES payments (id),
    message    VARCHAR(300) NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    -- An event can be delivered twice. This makes the second delivery harmless.
    CONSTRAINT ux_notification_once UNIQUE (user_id, payment_id)
);
CREATE INDEX ix_notifications_user ON notifications (user_id, id DESC);

CREATE TABLE reconciliation_runs (
    id                  BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    ran_at              TIMESTAMPTZ NOT NULL DEFAULT now(),
    accounts_checked    INT         NOT NULL,
    mismatched_accounts INT         NOT NULL,
    total_balance_paise BIGINT      NOT NULL
);
