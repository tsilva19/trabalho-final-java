CREATE TABLE IF NOT EXISTS order_items (
    id                    UUID            NOT NULL DEFAULT gen_random_uuid(),
    order_id              UUID            NOT NULL,
    product_id            VARCHAR(255)    NOT NULL,
    product_name          VARCHAR(500)    NOT NULL,
    quantity              INT             NOT NULL,
    unit_price_amount     NUMERIC(19, 2),
    unit_price_currency   VARCHAR(3),

    CONSTRAINT pk_order_items
        PRIMARY KEY (id),

    CONSTRAINT fk_order_items_order
        FOREIGN KEY (order_id) REFERENCES orders (id)
        ON DELETE RESTRICT,

    CONSTRAINT uq_order_items_product
        UNIQUE (order_id, product_id),

    CONSTRAINT chk_order_items_quantity
        CHECK (quantity > 0),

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

CREATE INDEX IF NOT EXISTS idx_order_items_order_id
    ON order_items (order_id);
