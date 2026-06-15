-- ============================================================
-- V2 — order_items
--
-- Entities within the Order aggregate (not an independent root).
-- Maps to domain class: br.com.marketplace.orderservice.domain.model.OrderItem
--
-- unit_price_* is NULL while the order is PENDING.
-- ConfirmOrderUseCase fetches the current price from the Catalog Service and
-- populates it before transitioning to CONFIRMED (ADR-002).
-- ============================================================

CREATE TABLE order_items (
    -- Surrogate PK: simplifies JPA mapping; domain identity is (order_id, product_id)
    id                    UUID            NOT NULL DEFAULT gen_random_uuid(),
    order_id              UUID            NOT NULL,
    product_id            VARCHAR(255)    NOT NULL,
    product_name          VARCHAR(500)    NOT NULL,
    quantity              INT             NOT NULL,
    -- Money value object split into two columns; both are NULL or both are set
    unit_price_amount     NUMERIC(19, 2),
    unit_price_currency   CHAR(3),

    CONSTRAINT pk_order_items
        PRIMARY KEY (id),

    CONSTRAINT fk_order_items_order
        FOREIGN KEY (order_id) REFERENCES orders (id)
        ON DELETE RESTRICT,

    -- Mirrors domain rule: duplicate productId increments quantity, never adds a new row
    CONSTRAINT uq_order_items_product
        UNIQUE (order_id, product_id),

    CONSTRAINT chk_order_items_quantity
        CHECK (quantity > 0),

    -- Enforces Money consistency: both components must be present or absent together
    CONSTRAINT chk_order_items_price_columns_consistent CHECK (
        (unit_price_amount IS NULL AND unit_price_currency IS NULL)
        OR
        (unit_price_amount IS NOT NULL AND unit_price_currency IS NOT NULL)
    ),

    CONSTRAINT chk_order_items_price_non_negative CHECK (
        unit_price_amount IS NULL OR unit_price_amount >= 0
    ),

    CONSTRAINT chk_order_items_currency CHECK (
        unit_price_currency IS NULL OR unit_price_currency ~ '^[A-Z]{3}$'
    )
);

-- Supports loading all items of an order (used by every Order aggregate load)
CREATE INDEX idx_order_items_order_id
    ON order_items (order_id);
