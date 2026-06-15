CREATE TABLE IF NOT EXISTS orders (
    id                  UUID            NOT NULL,
    customer_id         UUID            NOT NULL,
    status              VARCHAR(20)     NOT NULL,
    payment_attempts    INT             NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ     NOT NULL,
    updated_at          TIMESTAMPTZ     NOT NULL,
    version             INT             NOT NULL DEFAULT 0,

    CONSTRAINT pk_orders
        PRIMARY KEY (id),

    CONSTRAINT chk_orders_status CHECK (
        status IN ('PENDING', 'CONFIRMED', 'PAYMENT_PENDING', 'PAID', 'CANCELLED')
    ),

    CONSTRAINT chk_orders_payment_attempts CHECK (
        payment_attempts BETWEEN 0 AND 3
    )
);

CREATE INDEX IF NOT EXISTS idx_orders_customer_created
    ON orders (customer_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_orders_customer_active
    ON orders (customer_id)
    WHERE status IN ('PENDING', 'CONFIRMED', 'PAYMENT_PENDING');
