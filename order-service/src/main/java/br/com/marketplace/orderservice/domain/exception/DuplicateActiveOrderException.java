package br.com.marketplace.orderservice.domain.exception;

import br.com.marketplace.orderservice.domain.model.vo.CustomerId;

public class DuplicateActiveOrderException extends RuntimeException {

    private final CustomerId customerId;

    public DuplicateActiveOrderException(CustomerId customerId) {
        super("Customer " + customerId + " already has an active order (PENDING, CONFIRMED or PAYMENT_PENDING)");
        this.customerId = customerId;
    }

    public CustomerId customerId() {
        return customerId;
    }
}
