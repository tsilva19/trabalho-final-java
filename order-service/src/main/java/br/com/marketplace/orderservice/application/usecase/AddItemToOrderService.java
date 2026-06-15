package br.com.marketplace.orderservice.application.usecase;

import br.com.marketplace.orderservice.domain.exception.OrderNotFoundException;
import br.com.marketplace.orderservice.domain.model.Order;
import br.com.marketplace.orderservice.domain.port.in.AddItemToOrderUseCase;
import br.com.marketplace.orderservice.domain.port.out.OrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class AddItemToOrderService implements AddItemToOrderUseCase {

    private final OrderRepository orderRepository;

    AddItemToOrderService(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    /**
     * Business rules delegated to the domain aggregate:
     * - Order must be in PENDING state (InvalidOrderStateException otherwise).
     * - If the productId already exists, quantity is incremented instead of
     *   creating a duplicate item (enforced by Order.addItem).
     * - Unit price is NOT applied here; it is snapshotted at confirmation time.
     */
    @Override
    @Transactional
    public Order addItem(Command command) {
        Order order = orderRepository.findById(command.orderId())
                .orElseThrow(() -> new OrderNotFoundException(command.orderId()));

        order.addItem(command.productId(), command.productName(), command.quantity());

        return orderRepository.save(order);
    }
}
