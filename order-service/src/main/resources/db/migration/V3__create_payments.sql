-- ============================================================
-- V3 — payments
--
-- One row per payment attempt (up to 3 per order).
-- Maps to domain class: br.com.marketplace.orderservice.domain.model.Payment
--
-- gateway_payment_id is NULL until the gateway callback is received.
-- The UNIQUE partial index guarantees at most one PENDING payment per order,
-- enforcing the gateway handshake invariant at the database level.
-- ============================================================

CREATE TABLE payments (
    id                    UUID            NOT NULL,
    order_id              UUID            NOT NULL,
    -- Money value object; payment amount never changes after creation
    amount                NUMERIC(19, 2)  NOT NULL,
    currency              CHAR(3)         NOT NULL,
    status                VARCHAR(20)     NOT NULL,
    -- Set when the gateway responds (approve or reject callback)
    gateway_payment_id    VARCHAR(255),
    created_at            TIMESTAMPTZ     NOT NULL,
    updated_at            TIMESTAMPTZ     NOT NULL,
    -- JPA @Version for optimistic locking: guards against duplicate callback processing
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

-- Supports findPendingByOrderId() and general order payment history queries
CREATE INDEX idx_payments_order_id
    ON payments (order_id);

-- Partial unique index: enforces that only one PENDING payment can exist per order
-- at any time. A second attempt is only possible after the first is APPROVED/REJECTED.
CREATE UNIQUE INDEX idx_payments_order_pending_unique
    ON payments (order_id)
    WHERE status = 'PENDING';
