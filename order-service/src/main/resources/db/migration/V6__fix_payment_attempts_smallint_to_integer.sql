-- Corrects SMALLINT → INTEGER for payment_attempts.
-- Hibernate maps Java int to INTEGER (int4); SMALLINT (int2) fails schema validation.
ALTER TABLE orders
    ALTER COLUMN payment_attempts TYPE INTEGER USING payment_attempts::INTEGER;
