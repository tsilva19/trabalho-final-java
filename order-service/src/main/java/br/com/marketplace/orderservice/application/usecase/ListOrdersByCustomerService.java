package br.com.marketplace.orderservice.application.usecase;

import br.com.marketplace.orderservice.domain.model.Order;
import br.com.marketplace.orderservice.domain.model.vo.CustomerId;
import br.com.marketplace.orderservice.domain.port.in.ListOrdersByCustomerUseCase;
import br.com.marketplace.orderservice.domain.port.out.OrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
class ListOrdersByCustomerService implements ListOrdersByCustomerUseCase {

    private final OrderRepository orderRepository;

    ListOrdersByCustomerService(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Order> listByCustomer(CustomerId customerId) {
        return orderRepository.findByCustomerId(customerId);
    }
}
