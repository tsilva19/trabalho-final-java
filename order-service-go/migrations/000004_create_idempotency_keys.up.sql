CREATE TABLE IF NOT EXISTS idempotency_keys (
    idempotency_key     VARCHAR(255)    NOT NULL,
    result              TEXT            NOT NULL,
    created_at          TIMESTAMPTZ     NOT NULL,
    expires_at          TIMESTAMPTZ     NOT NULL,

    CONSTRAINT pk_idempotency_keys
        PRIMARY KEY (idempotency_key),

    CONSTRAINT chk_idempotency_keys_expiry CHECK (
        expires_at > created_at
    )
);

CREATE INDEX IF NOT EXISTS idx_idempotency_keys_expires_at
    ON idempotency_keys (expires_at);
