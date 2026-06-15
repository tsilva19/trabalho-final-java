package br.com.marketplace.orderservice.domain.port.in;

import br.com.marketplace.orderservice.domain.model.PaymentStatus;
import br.com.marketplace.orderservice.domain.model.vo.PaymentId;

/**
 * Processes an asynchronous callback from the payment gateway.
 *
 * Business rules enforced:
 * - APPROVED  → Payment.approve(), Order.markPaid(), notification sent.
 * - REJECTED  → Payment.reject(), Order.rejectPayment().
 *               If paymentAttempts reaches 3, Order auto-transitions to CANCELLED.
 * - Idempotent: repeated callbacks with the same idempotencyKey are silently ignored
 *   after the first successful processing (guards against duplicate delivery).
 */
public interface ProcessPaymentCallbackUseCase {

    record Command(
            PaymentId paymentId,
            String gatewayPaymentId,
            PaymentStatus callbackStatus,
            String idempotencyKey
    ) {}

    void processCallback(Command command);
}
