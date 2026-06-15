package br.com.marketplace.orderservice.infrastructure.adapter.out.persistence.repository;

import br.com.marketplace.orderservice.infrastructure.adapter.out.persistence.entity.IdempotencyKeyJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Optional;

public interface IdempotencyKeyJpaRepository extends JpaRepository<IdempotencyKeyJpaEntity, String> {

    /**
     * Returns the entry for the given key only if it has not yet expired.
     * The {@code idx_idempotency_keys_expires_at} index makes the expiry filter efficient.
     */
    Optional<IdempotencyKeyJpaEntity> findByIdempotencyKeyAndExpiresAtAfter(String idempotencyKey, Instant now);
}
