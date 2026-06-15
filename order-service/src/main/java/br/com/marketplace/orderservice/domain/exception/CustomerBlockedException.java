package br.com.marketplace.orderservice.domain.exception;

import br.com.marketplace.orderservice.domain.model.vo.CustomerId;

public class CustomerBlockedException extends RuntimeException {

    private final CustomerId customerId;

    public CustomerBlockedException(CustomerId customerId) {
        super("Customer is blocked or inactive: " + customerId);
        this.customerId = customerId;
    }

    public CustomerId customerId() {
        return customerId;
    }
}
