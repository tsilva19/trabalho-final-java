package br.com.marketplace.orderservice.domain.exception;

import br.com.marketplace.orderservice.domain.model.vo.OrderId;

public class InvalidOrderStateException extends RuntimeException {

    private final OrderId orderId;

    public InvalidOrderStateException(OrderId orderId, String reason) {
        super(String.format("Order %s invalid state transition: %s", orderId, reason));
        this.orderId = orderId;
    }

    public OrderId orderId() {
        return orderId;
    }
}
