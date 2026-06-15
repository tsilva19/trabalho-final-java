package br.com.marketplace.orderservice.domain.exception;

/**
 * Thrown when communication with the external payment gateway fails:
 * HTTP 503 from the gateway, a timeout, or the Resilience4j circuit breaker
 * opening after repeated failures.
 *
 * The Order state is NOT changed when this exception is raised — the caller
 * must handle it as a retriable transient failure.
 * Maps to HTTP 503 in the GlobalExceptionHandler.
 */
public class PaymentGatewayException extends RuntimeException {

    public PaymentGatewayException(String message) {
        super(message);
    }

    public PaymentGatewayException(String message, Throwable cause) {
        super(message, cause);
    }
}
