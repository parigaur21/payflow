-- Money is stored in paise (1 rupee = 100 paise).

CREATE TABLE users (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email         VARCHAR(254) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    full_name     VARCHAR(100) NOT NULL,
    role          VARCHAR(10)  NOT NULL DEFAULT 'USER' CHECK (role IN ('USER', 'ADMIN')),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_users_email ON users (lower(email));

CREATE TABLE accounts (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id       UUID REFERENCES users (id),
    type          VARCHAR(10) NOT NULL CHECK (type IN ('USER', 'SYSTEM')),
    currency      CHAR(3)     NOT NULL DEFAULT 'INR' CHECK (currency = 'INR'),
    balance_paise BIGINT      NOT NULL DEFAULT 0,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_account_owner CHECK ((type = 'USER') = (user_id IS NOT NULL)),
    CONSTRAINT ck_user_balance_not_negative CHECK (type = 'SYSTEM' OR balance_paise >= 0),
    CONSTRAINT ux_account_user_currency UNIQUE (user_id, currency)
);

CREATE TABLE payments (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    type            VARCHAR(10) NOT NULL CHECK (type IN ('TOP_UP', 'TRANSFER', 'REFUND')),
    status          VARCHAR(10) NOT NULL CHECK (status IN ('PENDING', 'COMPLETED', 'FAILED')),
    amount_paise    BIGINT      NOT NULL CHECK (amount_paise > 0),
    from_account_id UUID        NOT NULL REFERENCES accounts (id),
    to_account_id   UUID        NOT NULL REFERENCES accounts (id),
    initiated_by    UUID        NOT NULL REFERENCES users (id),
    refund_of       UUID REFERENCES payments (id),
    note            VARCHAR(140),
    failure_reason  VARCHAR(200),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_payment_accounts_differ CHECK (from_account_id <> to_account_id),
    CONSTRAINT ck_refund_has_original CHECK ((type = 'REFUND') = (refund_of IS NOT NULL))
);
CREATE INDEX ix_payments_from ON payments (from_account_id, created_at DESC);
CREATE INDEX ix_payments_to ON payments (to_account_id, created_at DESC);
CREATE UNIQUE INDEX ux_payment_refunded_once ON payments (refund_of) WHERE status <> 'FAILED';

CREATE TABLE ledger_entries (
    id                  BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    payment_id          UUID        NOT NULL REFERENCES payments (id),
    account_id          UUID        NOT NULL REFERENCES accounts (id),
    direction           VARCHAR(6)  NOT NULL CHECK (direction IN ('DEBIT', 'CREDIT')),
    amount_paise        BIGINT      NOT NULL CHECK (amount_paise > 0),
    balance_after_paise BIGINT      NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_ledger_payment ON ledger_entries (payment_id);
CREATE INDEX ix_ledger_account ON ledger_entries (account_id, id DESC);

CREATE TABLE idempotency_keys (
    user_id         UUID         NOT NULL REFERENCES users (id),
    idempotency_key VARCHAR(100) NOT NULL,
    request_hash    CHAR(64)     NOT NULL,
    payment_id      UUID REFERENCES payments (id),
    response_status INT,
    response_body   JSONB,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, idempotency_key)
);

-- The ledger is append-only: mistakes are corrected with new entries.
CREATE FUNCTION reject_ledger_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'ledger_entries is append-only';
END $$;
CREATE TRIGGER trg_ledger_append_only
    BEFORE UPDATE OR DELETE OR TRUNCATE ON ledger_entries
    FOR EACH STATEMENT EXECUTE FUNCTION reject_ledger_change();

-- Checked at commit, once both sides of the payment have been written.
CREATE FUNCTION check_payment_balanced() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    difference BIGINT;
BEGIN
    SELECT sum(CASE direction WHEN 'CREDIT' THEN amount_paise ELSE -amount_paise END)
      INTO difference
      FROM ledger_entries
     WHERE payment_id = NEW.payment_id;
    IF difference <> 0 THEN
        RAISE EXCEPTION 'ledger for payment % is not balanced (difference % paise)', NEW.payment_id, difference;
    END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER trg_ledger_balanced
    AFTER INSERT ON ledger_entries
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION check_payment_balanced();

-- Source of test money for top-ups. Its balance goes negative by design.
INSERT INTO accounts (id, type) VALUES ('00000000-0000-0000-0000-000000000001', 'SYSTEM');
