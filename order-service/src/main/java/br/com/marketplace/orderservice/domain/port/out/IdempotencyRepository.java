package br.com.marketplace.orderservice.domain.port.out;

import java.time.Duration;
import java.util.Optional;

/**
 * Persistence port for idempotency key storage (ADR-003).
 *
 * Stores a serialised HTTP response body keyed by {@code Idempotency-Key} header value.
 * On a duplicate request the application service detects the stored result and returns
 * it directly, without re-executing the use case.
 *
 * Implementations may use a dedicated DB table, Redis, or an in-memory store for tests.
 * TTL is enforced by the implementation; the domain only declares intent.
 */
public interface IdempotencyRepository {

    /** Returns the previously stored serialised result for the key, if present and not expired. */
    Optional<String> findResult(String idempotencyKey);

    /**
     * Stores the serialised result for the key.
     *
     * @param idempotencyKey the client-supplied key (UUID or opaque string)
     * @param serialisedResult the JSON response body to replay on duplicate requests
     * @param ttl how long to retain this entry (default: 24 h per ADR-003)
     */
    void saveResult(String idempotencyKey, String serialisedResult, Duration ttl);
}
