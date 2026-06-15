package br.com.marketplace.orderservice.application.usecase;

import br.com.marketplace.orderservice.domain.port.out.IdempotencyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.Optional;

/**
 * Application-layer facade over {@link IdempotencyRepository}.
 *
 * Centralises the default 24-hour TTL so use cases and controllers never
 * hard-code {@code Duration.ofHours(24)}, and provides named helpers
 * ({@link #isAlreadyProcessed}) that express intent more clearly than
 * {@code findResult(...).isPresent()}.
 *
 * Public visibility is intentional: controllers in the web layer inject this
 * service to replay stored HTTP response bodies on duplicate requests, keeping
 * the idempotency check in one place across all layers.
 */
@Service
public class IdempotencyService {

    static final Duration DEFAULT_TTL = Duration.ofHours(24);

    private final IdempotencyRepository repository;

    IdempotencyService(IdempotencyRepository repository) {
        this.repository = repository;
    }

    /**
     * Returns the stored result for {@code idempotencyKey} if present and
     * not yet expired. Empty when the key is new or has expired.
     */
    @Transactional(readOnly = true)
    public Optional<String> findResult(String idempotencyKey) {
        return repository.findResult(idempotencyKey);
    }

    /**
     * Returns {@code true} when the key was already processed and the entry
     * has not expired. Intended for {@code void} use cases that have no
     * meaningful result to deserialise.
     */
    @Transactional(readOnly = true)
    public boolean isAlreadyProcessed(String idempotencyKey) {
        return repository.findResult(idempotencyKey).isPresent();
    }

    /**
     * Stores {@code result} under {@code idempotencyKey} with the default
     * 24-hour TTL. Use this overload for all standard use cases.
     */
    @Transactional
    public void saveResult(String idempotencyKey, String result) {
        repository.saveResult(idempotencyKey, result, DEFAULT_TTL);
    }

    /**
     * Stores {@code result} with a caller-specified TTL. Prefer
     * {@link #saveResult(String, String)} unless a non-default retention is
     * explicitly required.
     */
    @Transactional
    public void saveResult(String idempotencyKey, String result, Duration ttl) {
        repository.saveResult(idempotencyKey, result, ttl);
    }
}
