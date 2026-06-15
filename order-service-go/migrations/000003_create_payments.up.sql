CREATE TABLE IF NOT EXISTS payments (
    id                    UUID            NOT NULL,
    order_id              UUID            NOT NULL,
    amount                NUMERIC(19, 2)  NOT NULL,
    currency              VARCHAR(3)      NOT NULL,
    status                VARCHAR(20)     NOT NULL,
    gateway_payment_id    VARCHAR(255),
    created_at            TIMESTAMPTZ     NOT NULL,
    updated_at            TIMESTAMPTZ     NOT NULL,
    version               INT             NOT NULL DEFAULT 0,

    CONSTRAINT pk_payments
        PRIMARY KEY (id),

    CONSTRAINT fk_payments_order
        FOREIGN KEY (order_id) REFERENCES orders (id)
        ON DELETE RESTRICT,

    CONSTRAINT chk_payments_status CHECK (
        status IN ('PENDING', 'APPROVED', 'REJECTED')
    ),

    CONSTRAINT chk_payments_amount CHECK (
        amount > 0
    ),

    CONSTRAINT chk_payments_currency CHECK (
        currency ~ '^[A-Z]{3}$'
    )
);

CREATE INDEX IF NOT EXISTS idx_payments_order_id
    ON payments (order_id);

CREATE UNIQUE INDEX IF NOT EXISTS idx_payments_order_pending_unique
    ON payments (order_id)
    WHERE status = 'PENDING';
