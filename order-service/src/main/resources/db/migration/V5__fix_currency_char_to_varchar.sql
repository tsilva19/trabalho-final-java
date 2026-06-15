-- Corrects CHAR(3) → VARCHAR(3) for currency columns.
-- CHAR(3) (bpchar) conflicts with Hibernate's default VARCHAR mapping for String fields.
ALTER TABLE order_items
    ALTER COLUMN unit_price_currency TYPE VARCHAR(3) USING unit_price_currency::VARCHAR;

ALTER TABLE payments
    ALTER COLUMN currency TYPE VARCHAR(3) USING currency::VARCHAR;
