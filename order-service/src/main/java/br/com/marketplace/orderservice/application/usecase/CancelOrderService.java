package br.com.marketplace.orderservice.application.usecase;

import br.com.marketplace.orderservice.domain.exception.OrderNotFoundException;
import br.com.marketplace.orderservice.domain.model.Order;
import br.com.marketplace.orderservice.domain.port.in.CancelOrderUseCase;
import br.com.marketplace.orderservice.domain.port.out.NotificationServicePort;
import br.com.marketplace.orderservice.domain.port.out.OrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class CancelOrderService implements CancelOrderUseCase {

    private final OrderRepository orderRepository;
    private final NotificationServicePort notificationServicePort;
    private final OrderMetrics metrics;

    CancelOrderService(OrderRepository orderRepository,
                       NotificationServicePort notificationServicePort,
                       OrderMetrics metrics) {
        this.orderRepository = orderRepository;
        this.notificationServicePort = notificationServicePort;
        this.metrics = metrics;
    }

    /**
     * Cancels the order. The domain enforces:
     * - CANCELLED orders throw InvalidOrderStateException (immutable — rule 8).
     * - PAID orders cannot be cancelled (rule 9).
     * - PAYMENT_PENDING orders cannot be directly cancelled; the caller must
     *   wait for the gateway callback (which may auto-cancel after 3 rejections).
     *
     * A fire-and-forget ORDER_CANCELLED notification is sent after a successful
     * cancellation. Notification failures are swallowed by the adapter's CB fallback
     * and do not roll back the business transaction.
     */
    @Override
    @Transactional
    public Order cancelOrder(Command command) {
        Order order = orderRepository.findById(command.orderId())
                .orElseThrow(() -> new OrderNotFoundException(command.orderId()));

        order.cancel();
        Order saved = orderRepository.save(order);
        metrics.recordOrderCancelled("user_requested");

        // Fire-and-forget — failures are logged, never propagated.
        notificationServicePort.notifyOrderCancelled(saved.customerId(), saved.id());

        return saved;
    }
}
