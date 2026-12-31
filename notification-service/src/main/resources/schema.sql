CREATE TABLE IF NOT EXISTS notifications (
    event_id uuid PRIMARY KEY,
    order_id uuid NOT NULL,
    event_type text NOT NULL CHECK (event_type IN ('OrderConfirmed','OrderRefunded')),
    account_id uuid NOT NULL,
    occurred_at timestamptz NOT NULL,
    status text NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING','RESOLVING','SENDING','SENT','FAILED','UNCERTAIN')),
    attempts integer NOT NULL DEFAULT 0,
    next_attempt_at timestamptz NOT NULL DEFAULT now(),
    lease uuid,
    accepted_at timestamptz,
    reason text,
    UNIQUE (order_id, event_type)
);
CREATE INDEX IF NOT EXISTS notifications_due ON notifications (next_attempt_at)
    WHERE status IN ('PENDING','RESOLVING','SENDING');
