package br.com.marketplace.orderservice.domain.port.in;

import br.com.marketplace.orderservice.domain.model.Payment;
import br.com.marketplace.orderservice.domain.model.vo.OrderId;

/**
 * Sends a payment request to the external gateway for a CONFIRMED order.
 *
 * Business rules enforced:
 * - Order must be CONFIRMED (transitions it to PAYMENT_PENDING).
 * - A new Payment entity is created for each attempt (up to 3 total).
 * - Idempotent: repeated calls with the same idempotencyKey return the existing Payment
 *   without re-sending to the gateway.
 */
public interface InitiatePaymentUseCase {

    record Command(OrderId orderId, String idempotencyKey) {}

    Payment initiatePayment(Command command);
}
