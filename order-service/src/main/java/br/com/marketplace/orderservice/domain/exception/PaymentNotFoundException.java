package br.com.marketplace.orderservice.domain.exception;

import br.com.marketplace.orderservice.domain.model.vo.PaymentId;

/**
 * Thrown when a Payment record cannot be found by its identifier.
 * Maps to HTTP 404 in the GlobalExceptionHandler.
 */
public class PaymentNotFoundException extends RuntimeException {

    private final PaymentId paymentId;

    public PaymentNotFoundException(PaymentId paymentId) {
        super("Payment not found: " + paymentId);
        this.paymentId = paymentId;
    }

    public PaymentId paymentId() {
        return paymentId;
    }
}
