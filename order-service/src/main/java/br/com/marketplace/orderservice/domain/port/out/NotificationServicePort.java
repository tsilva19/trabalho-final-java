package br.com.marketplace.orderservice.domain.port.out;

import br.com.marketplace.orderservice.domain.model.vo.CustomerId;
import br.com.marketplace.orderservice.domain.model.vo.OrderId;

/**
 * Published-Language port toward the Notification bounded context.
 *
 * Calls are fire-and-forget: failures are logged but do not roll back the
 * business transaction. Implementations call {@code POST /notifications} on
 * WireMock (or the real notification-service).
 *
 * Resilience4j circuit breaker is applied in the adapter; the domain never
 * sees a network exception from this port.
 */
public interface NotificationServicePort {

    /** Sent after {@link br.com.marketplace.orderservice.domain.model.Order#markPaid()} succeeds. */
    void notifyOrderPaid(CustomerId customerId, OrderId orderId);

    /** Sent after an order reaches CANCELLED for any reason. */
    void notifyOrderCancelled(CustomerId customerId, OrderId orderId);
}
