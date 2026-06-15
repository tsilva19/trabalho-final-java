package br.com.marketplace.orderservice.infrastructure.adapter.out.persistence.mapper;

import br.com.marketplace.orderservice.domain.model.Order;
import br.com.marketplace.orderservice.domain.model.OrderItem;
import br.com.marketplace.orderservice.domain.model.vo.CustomerId;
import br.com.marketplace.orderservice.domain.model.vo.Money;
import br.com.marketplace.orderservice.domain.model.vo.OrderId;
import br.com.marketplace.orderservice.infrastructure.adapter.out.persistence.entity.OrderItemJpaEntity;
import br.com.marketplace.orderservice.infrastructure.adapter.out.persistence.entity.OrderJpaEntity;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class OrderPersistenceMapper {

    // ── Domain → JPA ──────────────────────────────────────────────────────────

    /** Converts a domain Order to a new (detached) JPA entity for first-time persistence. */
    public OrderJpaEntity toJpa(Order order) {
        OrderJpaEntity entity = new OrderJpaEntity();
        entity.setId(order.id().value());
        entity.setCustomerId(order.customerId().value());
        entity.setStatus(order.status());
        entity.setPaymentAttempts(order.paymentAttempts());
        entity.setCreatedAt(order.createdAt());
        entity.setUpdatedAt(order.updatedAt());
        entity.setVersion(order.version());

        List<OrderItemJpaEntity> itemEntities = order.items().stream()
                .map(item -> toItemJpa(item, entity))
                .toList();
        entity.getItems().addAll(itemEntities);

        return entity;
    }

    /**
     * Converts a single domain OrderItem to a JPA entity linked to its parent.
     * Leaves {@code id} null for new items; {@code @GeneratedValue} will assign a UUID
     * before INSERT. Existing items (from load-and-merge) keep their DB-assigned UUID.
     */
    public OrderItemJpaEntity toItemJpa(OrderItem item, OrderJpaEntity orderEntity) {
        OrderItemJpaEntity entity = new OrderItemJpaEntity();
        entity.setOrder(orderEntity);
        entity.setProductId(item.productId());
        entity.setProductName(item.productName());
        entity.setQuantity(item.quantity());
        if (item.unitPrice() != null) {
            entity.setUnitPriceAmount(item.unitPrice().amount());
            entity.setUnitPriceCurrency(item.unitPrice().currency());
        }
        return entity;
    }

    // ── JPA → Domain ──────────────────────────────────────────────────────────

    public Order toDomain(OrderJpaEntity entity) {
        OrderId orderId = OrderId.of(entity.getId());
        List<OrderItem> items = entity.getItems().stream()
                .map(item -> toItemDomain(item, orderId))
                .toList();
        return Order.reconstitute(
                orderId,
                CustomerId.of(entity.getCustomerId()),
                items,
                entity.getStatus(),
                entity.getPaymentAttempts(),
                entity.getCreatedAt(),
                entity.getUpdatedAt(),
                entity.getVersion()
        );
    }

    private OrderItem toItemDomain(OrderItemJpaEntity entity, OrderId orderId) {
        Money unitPrice = entity.getUnitPriceAmount() != null
                ? Money.of(entity.getUnitPriceAmount(), entity.getUnitPriceCurrency())
                : null;
        return OrderItem.reconstitute(
                orderId,
                entity.getProductId(),
                entity.getProductName(),
                entity.getQuantity(),
                unitPrice
        );
    }
}
