package br.com.marketplace.orderservice.domain.port.in;

import br.com.marketplace.orderservice.domain.model.Order;
import br.com.marketplace.orderservice.domain.model.vo.CustomerId;

import java.util.List;

/**
 * Returns all orders that belong to a given customer, in descending creation order.
 * Returns an empty list (not an exception) when the customer has no orders.
 */
public interface ListOrdersByCustomerUseCase {

    List<Order> listByCustomer(CustomerId customerId);
}
