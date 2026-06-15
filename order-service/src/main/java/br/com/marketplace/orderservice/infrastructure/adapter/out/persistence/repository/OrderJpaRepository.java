package br.com.marketplace.orderservice.infrastructure.adapter.out.persistence.repository;

import br.com.marketplace.orderservice.domain.model.OrderStatus;
import br.com.marketplace.orderservice.infrastructure.adapter.out.persistence.entity.OrderJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface OrderJpaRepository extends JpaRepository<OrderJpaEntity, UUID> {

    /**
     * Existence check used by CreateOrderUseCase to enforce the one-active-order-per-customer
     * rule. Hits the partial index {@code idx_orders_customer_active} (only indexes PENDING,
     * CONFIRMED, PAYMENT_PENDING rows).
     */
    boolean existsByCustomerIdAndStatusIn(UUID customerId, Collection<OrderStatus> statuses);

    /**
     * Filtered list used when a caller needs the actual order entities matching a set of
     * statuses, e.g. admin queries or internal reporting. Ordered by creation date descending
     * so the most recent orders appear first.
     */
    List<OrderJpaEntity> findByCustomerIdAndStatusInOrderByCreatedAtDesc(
            UUID customerId, Collection<OrderStatus> statuses);

    /**
     * Full history for ListOrdersByCustomerUseCase. Returns all orders regardless of status,
     * ordered by creation date descending.
     */
    List<OrderJpaEntity> findByCustomerIdOrderByCreatedAtDesc(UUID customerId);
}
