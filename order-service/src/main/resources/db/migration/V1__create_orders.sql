-- ============================================================
-- V1 — orders
--
-- Aggregate root for the order lifecycle.
-- Maps to domain class: br.com.marketplace.orderservice.domain.model.Order
-- ============================================================

CREATE TABLE orders (
    id                  UUID            NOT NULL,
    customer_id         UUID            NOT NULL,
    status              VARCHAR(20)     NOT NULL,
    -- Tracks gateway rejection count; auto-cancels when it reaches 3 (Order.MAX_PAYMENT_ATTEMPTS)
    payment_attempts    INT             NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ     NOT NULL,
    updated_at          TIMESTAMPTZ     NOT NULL,
    -- JPA @Version for optimistic locking (ADR-001); starts at 0, incremented by Hibernate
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

-- Supports ListOrdersByCustomerUseCase (ORDER BY created_at DESC)
CREATE INDEX idx_orders_customer_created
    ON orders (customer_id, created_at DESC);

-- Partial index: only indexes active rows for the existsActiveOrderForCustomer() check.
-- Stays small as orders accumulate because PAID/CANCELLED rows are excluded.
CREATE INDEX idx_orders_customer_active
    ON orders (customer_id)
    WHERE status IN ('PENDING', 'CONFIRMED', 'PAYMENT_PENDING');
