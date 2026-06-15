package br.com.marketplace.orderservice.infrastructure.adapter.out.persistence;

import br.com.marketplace.orderservice.domain.port.out.IdempotencyRepository;
import br.com.marketplace.orderservice.infrastructure.adapter.out.persistence.entity.IdempotencyKeyJpaEntity;
import br.com.marketplace.orderservice.infrastructure.adapter.out.persistence.repository.IdempotencyKeyJpaRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

@Component
class IdempotencyPersistenceAdapter implements IdempotencyRepository {

    private final IdempotencyKeyJpaRepository jpaRepository;

    IdempotencyPersistenceAdapter(IdempotencyKeyJpaRepository jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<String> findResult(String idempotencyKey) {
        return jpaRepository.findByIdempotencyKeyAndExpiresAtAfter(idempotencyKey, Instant.now())
                .map(IdempotencyKeyJpaEntity::getResult);
    }

    @Override
    @Transactional
    public void saveResult(String idempotencyKey, String serialisedResult, Duration ttl) {
        Instant now = Instant.now();
        IdempotencyKeyJpaEntity entity = new IdempotencyKeyJpaEntity();
        entity.setIdempotencyKey(idempotencyKey);
        entity.setResult(serialisedResult);
        entity.setCreatedAt(now);
        entity.setExpiresAt(now.plus(ttl));
        jpaRepository.save(entity);
    }
}
