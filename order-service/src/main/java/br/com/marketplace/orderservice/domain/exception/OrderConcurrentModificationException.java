package br.com.marketplace.orderservice.domain.exception;

import br.com.marketplace.orderservice.domain.model.vo.OrderId;

/**
 * Thrown when optimistic locking detects a concurrent modification of the same
 * Order aggregate (ADR-001).
 *
 * The JPA adapter catches {@code OptimisticLockException} / {@code ObjectOptimisticLockingFailureException}
 * and re-throws this domain exception, keeping the domain free of ORM types.
 *
 * Maps to HTTP 409 Conflict in the GlobalExceptionHandler.
 * Clients SHOULD retry the operation after a brief back-off.
 */
public class OrderConcurrentModificationException extends RuntimeException {

    private final OrderId orderId;

    public OrderConcurrentModificationException(OrderId orderId) {
        super("Order " + orderId + " was concurrently modified. Please retry the operation.");
        this.orderId = orderId;
    }

    public OrderConcurrentModificationException(OrderId orderId, Throwable cause) {
        super("Order " + orderId + " was concurrently modified. Please retry the operation.", cause);
        this.orderId = orderId;
    }

    public OrderId orderId() {
        return orderId;
    }
}
