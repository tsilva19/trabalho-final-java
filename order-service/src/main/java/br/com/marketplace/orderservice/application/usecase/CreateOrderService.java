package br.com.marketplace.orderservice.application.usecase;

import br.com.marketplace.orderservice.domain.exception.DuplicateActiveOrderException;
import br.com.marketplace.orderservice.domain.model.Order;
import br.com.marketplace.orderservice.domain.port.in.CreateOrderUseCase;
import br.com.marketplace.orderservice.domain.port.out.CustomerServicePort;
import br.com.marketplace.orderservice.domain.port.out.OrderRepository;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class CreateOrderService implements CreateOrderUseCase {

    private final OrderRepository orderRepository;
    private final CustomerServicePort customerServicePort;
    private final OrderMetrics metrics;

    CreateOrderService(OrderRepository orderRepository,
                       CustomerServicePort customerServicePort,
                       OrderMetrics metrics) {
        this.orderRepository = orderRepository;
        this.customerServicePort = customerServicePort;
        this.metrics = metrics;
    }

    /**
     * Business rules (in execution order):
     * 1. Customer must be ACTIVE — validated via CustomerServicePort.
     *    Throws CustomerBlockedException or CustomerNotFoundException.
     * 2. Customer must have no order in PENDING / CONFIRMED / PAYMENT_PENDING.
     *    Throws DuplicateActiveOrderException.
     * 3. Create and persist a new PENDING order.
     *
     * The duplicate-order check is inside the transaction so that a concurrent
     * creation attempt by the same customer is detected by the partial index
     * (idx_orders_customer_active) or by Optimistic Locking, preventing two
     * active orders from coexisting.
     */
    @Override
    @Transactional
    public Order createOrder(Command command) {
        Timer.Sample sample = metrics.startTimer();
        try {
            customerServicePort.validateActive(command.customerId());

            if (orderRepository.existsActiveOrderForCustomer(command.customerId())) {
                throw new DuplicateActiveOrderException(command.customerId());
            }

            Order saved = orderRepository.save(Order.create(command.customerId()));
            metrics.recordOrderCreated();
            return saved;
        } finally {
            sample.stop(metrics.orderCreationTimer);
        }
    }
}
