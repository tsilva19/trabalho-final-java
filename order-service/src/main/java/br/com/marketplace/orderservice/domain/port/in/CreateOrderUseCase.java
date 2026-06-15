package br.com.marketplace.orderservice.domain.port.in;

import br.com.marketplace.orderservice.domain.model.Order;
import br.com.marketplace.orderservice.domain.model.vo.CustomerId;

/**
 * Creates a new order in PENDING state for an active customer.
 *
 * Business rules enforced:
 * - Customer must be ACTIVE (validated via CustomerServicePort).
 * - Customer must have no existing order in PENDING, CONFIRMED or PAYMENT_PENDING
 *   (DuplicateActiveOrderException otherwise).
 */
public interface CreateOrderUseCase {

    record Command(CustomerId customerId) {}

    Order createOrder(Command command);
}
