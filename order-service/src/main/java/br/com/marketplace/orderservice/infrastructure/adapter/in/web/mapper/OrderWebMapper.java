package br.com.marketplace.orderservice.infrastructure.adapter.in.web.mapper;

import br.com.marketplace.orderservice.domain.model.vo.Money;
import br.com.marketplace.orderservice.domain.model.Order;
import br.com.marketplace.orderservice.domain.model.OrderItem;
import br.com.marketplace.orderservice.infrastructure.adapter.in.web.dto.MoneyResponse;
import br.com.marketplace.orderservice.infrastructure.adapter.in.web.dto.OrderItemResponse;
import br.com.marketplace.orderservice.infrastructure.adapter.in.web.dto.OrderResponse;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

@Component
public class OrderWebMapper {

    public OrderResponse toResponse(Order order) {
        List<OrderItemResponse> items = order.items().stream()
                .map(this::toItemResponse)
                .toList();

        MoneyResponse total = computeTotal(order);

        return new OrderResponse(
                order.id().value().toString(),
                order.customerId().value().toString(),
                order.status().name(),
                items,
                total,
                order.paymentAttempts(),
                order.createdAt(),
                order.updatedAt()
        );
    }

    public OrderItemResponse toItemResponse(OrderItem item) {
        MoneyResponse unitPrice = item.unitPrice() != null ? toMoneyResponse(item.unitPrice()) : null;
        MoneyResponse subtotal = item.unitPrice() != null
                ? new MoneyResponse(
                        item.unitPrice().amount()
                                .multiply(BigDecimal.valueOf(item.quantity())),
                        item.unitPrice().currency())
                : null;

        return new OrderItemResponse(
                item.productId(),
                item.productName(),
                item.quantity(),
                unitPrice,
                subtotal
        );
    }

    public MoneyResponse toMoneyResponse(Money money) {
        return new MoneyResponse(money.amount(), money.currency());
    }

    private MoneyResponse computeTotal(Order order) {
        String currency = order.items().stream()
                .filter(i -> i.unitPrice() != null)
                .map(i -> i.unitPrice().currency())
                .findFirst()
                .orElse("BRL");

        BigDecimal total = order.items().stream()
                .filter(i -> i.unitPrice() != null)
                .map(i -> i.unitPrice().amount().multiply(BigDecimal.valueOf(i.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        return new MoneyResponse(total, currency);
    }
}
