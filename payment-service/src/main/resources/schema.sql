CREATE TABLE IF NOT EXISTS payments (
    order_id uuid PRIMARY KEY,
    issuer text NOT NULL,
    subject text NOT NULL,
    amount bigint NOT NULL CHECK (amount > 0),
    currency varchar(3) NOT NULL,
    hold_until timestamptz NOT NULL,
    state text NOT NULL,
    link_id text UNIQUE,
    checkout_url text,
    charge_id text UNIQUE,
    refund_id text UNIQUE,
    next_run timestamptz,
    paid_notice boolean NOT NULL DEFAULT false,
    lease uuid,
    lease_until timestamptz
);
CREATE INDEX IF NOT EXISTS payments_due ON payments (next_run) WHERE next_run IS NOT NULL;

CREATE TABLE IF NOT EXISTS payment_events (
    event_id text PRIMARY KEY,
    order_id uuid NOT NULL REFERENCES payments(order_id),
    received_at timestamptz NOT NULL DEFAULT now()
);
