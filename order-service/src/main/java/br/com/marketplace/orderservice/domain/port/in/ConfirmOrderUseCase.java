package br.com.marketplace.orderservice.domain.port.in;

import br.com.marketplace.orderservice.domain.model.Order;
import br.com.marketplace.orderservice.domain.model.vo.OrderId;

/**
 * Transitions an order from PENDING to CONFIRMED.
 *
 * Business rules enforced:
 * - Order must be PENDING with at least one item.
 * - Current price of every item is fetched from the Catalog Service and applied
 *   before the state transition (ADR-002: price is snapshotted at confirmation time).
 * - Idempotent: repeated calls with the same idempotencyKey return the already-confirmed order.
 */
public interface ConfirmOrderUseCase {

    record Command(OrderId orderId, String idempotencyKey) {}

    Order confirmOrder(Command command);
}
