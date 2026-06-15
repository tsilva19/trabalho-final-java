package br.com.marketplace.orderservice.domain.exception;

import br.com.marketplace.orderservice.domain.model.vo.CustomerId;

/**
 * Thrown when the Customer Service responds with HTTP 404 for a given customer id.
 * Maps to HTTP 404 in the GlobalExceptionHandler.
 */
public class CustomerNotFoundException extends RuntimeException {

    private final CustomerId customerId;

    public CustomerNotFoundException(CustomerId customerId) {
        super("Customer not found: " + customerId);
        this.customerId = customerId;
    }

    public CustomerId customerId() {
        return customerId;
    }
}
