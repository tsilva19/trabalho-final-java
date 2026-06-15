package br.com.marketplace.orderservice.domain.port.in;

import br.com.marketplace.orderservice.domain.model.Order;
import br.com.marketplace.orderservice.domain.model.vo.OrderId;

/**
 * Cancels an order that is still in PENDING or CONFIRMED state.
 *
 * Business rules enforced:
 * - PAID orders cannot be cancelled (InvalidOrderStateException).
 * - PAYMENT_PENDING orders cannot be directly cancelled; the caller must wait
 *   for the gateway callback which may auto-cancel after 3 rejections.
 * - Cancelling an already-CANCELLED order is a no-op (idempotent).
 */
public interface CancelOrderUseCase {

    record Command(OrderId orderId) {}

    Order cancelOrder(Command command);
}
