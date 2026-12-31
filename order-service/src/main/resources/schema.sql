CREATE TABLE IF NOT EXISTS orders (
    id uuid PRIMARY KEY,
    issuer text NOT NULL,
    subject text NOT NULL,
    checkout_key uuid NOT NULL,
    status text NOT NULL CHECK (status IN ('PENDING_RESERVATION', 'AWAITING_PAYMENT', 'STOCK_REJECTED', 'EXPIRED')),
    created_at timestamptz NOT NULL DEFAULT now(),
    currency varchar(3) NOT NULL,
    subtotal numeric NOT NULL CHECK (subtotal > 0),
    reservation_expires_at timestamptz,
    attempt_token uuid,
    next_attempt_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (issuer, subject, checkout_key)
);

CREATE INDEX IF NOT EXISTS orders_due ON orders (next_attempt_at) WHERE status = 'PENDING_RESERVATION';
CREATE INDEX IF NOT EXISTS orders_owner ON orders (issuer, subject, created_at DESC, id);

CREATE TABLE IF NOT EXISTS order_items (
    order_id uuid NOT NULL REFERENCES orders(id),
    product_id bigint NOT NULL,
    sku text NOT NULL,
    name text NOT NULL,
    quantity integer NOT NULL CHECK (quantity > 0),
    unit_price numeric(16,4) NOT NULL CHECK (unit_price > 0),
    PRIMARY KEY (order_id, product_id),
    UNIQUE (order_id, sku)
);

CREATE TABLE IF NOT EXISTS order_payment_outcomes (
    order_id uuid PRIMARY KEY REFERENCES orders(id),
    outcome text NOT NULL CHECK (outcome IN ('CONFIRMED', 'PAYMENT_CANCELLED', 'REFUND_PENDING', 'REFUNDED'))
);

CREATE TABLE IF NOT EXISTS order_outbox (
    event_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id uuid NOT NULL REFERENCES orders(id),
    event_type text NOT NULL CHECK (event_type IN ('OrderConfirmed', 'OrderRefunded')),
    occurred_at timestamptz NOT NULL DEFAULT now(),
    published_at timestamptz,
    UNIQUE (order_id, event_type)
);
CREATE INDEX IF NOT EXISTS order_outbox_pending ON order_outbox (occurred_at, event_id) WHERE published_at IS NULL;
