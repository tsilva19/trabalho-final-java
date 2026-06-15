package br.com.marketplace.orderservice.domain.port.out;

import br.com.marketplace.orderservice.domain.model.Payment;
import br.com.marketplace.orderservice.domain.model.vo.OrderId;
import br.com.marketplace.orderservice.domain.model.vo.PaymentId;

import java.util.Optional;

/**
 * Persistence port for the {@link Payment} aggregate.
 */
public interface PaymentRepository {

    /** Persists a new payment or updates an existing one. Returns the saved state. */
    Payment save(Payment payment);

    Optional<Payment> findById(PaymentId id);

    /**
     * Returns the most recent PENDING payment for an order, if any.
     * Used by ProcessPaymentCallbackUseCase to locate the payment being resolved.
     */
    Optional<Payment> findPendingByOrderId(OrderId orderId);
}
