package br.com.marketplace.orderservice.domain.port.out;

import br.com.marketplace.orderservice.domain.model.Order;
import br.com.marketplace.orderservice.domain.model.vo.CustomerId;
import br.com.marketplace.orderservice.domain.model.vo.OrderId;

import java.util.List;
import java.util.Optional;

/**
 * Persistence port for the {@link Order} aggregate.
 *
 * Implementations live in {@code infrastructure.adapter.out.persistence}.
 * The domain never imports JPA or any ORM type directly.
 */
public interface OrderRepository {

    /** Persists a new order or updates an existing one. Returns the saved state. */
    Order save(Order order);

    Optional<Order> findById(OrderId id);

    /** Used by CreateOrderUseCase to enforce the "one active order per customer" rule. */
    boolean existsActiveOrderForCustomer(CustomerId customerId);

    List<Order> findByCustomerId(CustomerId customerId);
}
