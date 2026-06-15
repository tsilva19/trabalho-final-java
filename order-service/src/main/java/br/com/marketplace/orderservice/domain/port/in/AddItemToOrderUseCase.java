package br.com.marketplace.orderservice.domain.port.in;

import br.com.marketplace.orderservice.domain.model.Order;
import br.com.marketplace.orderservice.domain.model.vo.OrderId;

/**
 * Adds a product to a PENDING order, or increments its quantity if already present.
 *
 * Business rules enforced:
 * - Order must be in PENDING state.
 * - Duplicate productId → quantity is incremented, no new item is created.
 * - Unit price is NOT set here; it is fetched from the Catalog Service at confirmation time.
 */
public interface AddItemToOrderUseCase {

    record Command(OrderId orderId, String productId, String productName, int quantity) {}

    Order addItem(Command command);
}
