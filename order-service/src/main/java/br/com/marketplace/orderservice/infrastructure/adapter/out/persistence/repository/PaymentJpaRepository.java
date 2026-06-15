package br.com.marketplace.orderservice.infrastructure.adapter.out.persistence.repository;

import br.com.marketplace.orderservice.domain.model.PaymentStatus;
import br.com.marketplace.orderservice.infrastructure.adapter.out.persistence.entity.PaymentJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentJpaRepository extends JpaRepository<PaymentJpaEntity, UUID> {

    /**
     * Returns all payment attempts for an order, ordered by creation date ascending
     * (attempt 1 first). Used for audit and to count total attempts from the DB side
     * when rebuilding state outside the aggregate.
     */
    List<PaymentJpaEntity> findByOrderIdOrderByCreatedAtAsc(UUID orderId);

    /**
     * Targets the partial unique index {@code idx_payments_order_pending_unique}.
     * Returns the single PENDING payment for an order — at most one can exist at a time.
     * Used by ProcessPaymentCallbackUseCase to locate the payment being resolved.
     */
    Optional<PaymentJpaEntity> findByOrderIdAndStatus(UUID orderId, PaymentStatus status);
}
