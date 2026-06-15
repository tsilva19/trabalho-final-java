package br.com.marketplace.orderservice.domain.port.in;

import br.com.marketplace.orderservice.domain.model.Order;
import br.com.marketplace.orderservice.domain.model.vo.OrderId;

/**
 * Retrieves a single order by its identifier.
 *
 * Throws {@link br.com.marketplace.orderservice.domain.exception.OrderNotFoundException}
 * when no order exists for the given id.
 */
public interface GetOrderUseCase {

    Order getOrder(OrderId orderId);
}
