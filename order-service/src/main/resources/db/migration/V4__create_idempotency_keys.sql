-- ============================================================
-- V4 — idempotency_keys
--
-- Stores serialised HTTP response bodies keyed by the Idempotency-Key header (ADR-003).
-- On a duplicate request the application replays the stored result without
-- re-executing the use case.
--
-- TTL default: 24 hours (enforced by the application; expires_at is the hard deadline).
-- Expired rows are not automatically removed — a scheduled task or lazy cleanup
-- deletes rows WHERE expires_at < NOW().
-- ============================================================

CREATE TABLE idempotency_keys (
    -- The client-supplied key (UUID recommended, opaque string accepted)
    idempotency_key     VARCHAR(255)    NOT NULL,
    -- Serialised JSON of the HTTP response body to replay on duplicate requests
    result              TEXT            NOT NULL,
    created_at          TIMESTAMPTZ     NOT NULL,
    expires_at          TIMESTAMPTZ     NOT NULL,

    CONSTRAINT pk_idempotency_keys
        PRIMARY KEY (idempotency_key),

    CONSTRAINT chk_idempotency_keys_expiry CHECK (
        expires_at > created_at
    )
);

-- Supports cleanup queries and fast detection of expired keys
CREATE INDEX idx_idempotency_keys_expires_at
    ON idempotency_keys (expires_at);
