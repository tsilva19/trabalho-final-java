package br.com.marketplace.orderservice.infrastructure.adapter.out.persistence;

import br.com.marketplace.orderservice.domain.exception.OrderConcurrentModificationException;
import br.com.marketplace.orderservice.domain.model.Order;
import br.com.marketplace.orderservice.domain.model.OrderItem;
import br.com.marketplace.orderservice.domain.model.OrderStatus;
import br.com.marketplace.orderservice.domain.model.vo.CustomerId;
import br.com.marketplace.orderservice.domain.model.vo.OrderId;
import br.com.marketplace.orderservice.domain.port.out.OrderRepository;
import br.com.marketplace.orderservice.infrastructure.adapter.out.persistence.entity.OrderItemJpaEntity;
import br.com.marketplace.orderservice.infrastructure.adapter.out.persistence.entity.OrderJpaEntity;
import br.com.marketplace.orderservice.infrastructure.adapter.out.persistence.mapper.OrderPersistenceMapper;
import br.com.marketplace.orderservice.infrastructure.adapter.out.persistence.repository.OrderJpaRepository;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Component
class OrderPersistenceAdapter implements OrderRepository {

    private static final Set<OrderStatus> ACTIVE_STATUSES =
            Set.of(OrderStatus.PENDING, OrderStatus.CONFIRMED, OrderStatus.PAYMENT_PENDING);

    private final OrderJpaRepository jpaRepository;
    private final OrderPersistenceMapper mapper;

    OrderPersistenceAdapter(OrderJpaRepository jpaRepository, OrderPersistenceMapper mapper) {
        this.jpaRepository = jpaRepository;
        this.mapper = mapper;
    }

    @Override
    @Transactional
    public Order save(Order order) {
        OrderJpaEntity entity = jpaRepository.findById(order.id().value())
                .map(existing -> mergeInto(existing, order))
                .orElseGet(() -> mapper.toJpa(order));
        try {
            return mapper.toDomain(jpaRepository.save(entity));
        } catch (ObjectOptimisticLockingFailureException e) {
            throw new OrderConcurrentModificationException(order.id(), e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Order> findById(OrderId id) {
        return jpaRepository.findById(id.value()).map(mapper::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean existsActiveOrderForCustomer(CustomerId customerId) {
        return jpaRepository.existsByCustomerIdAndStatusIn(customerId.value(), ACTIVE_STATUSES);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Order> findByCustomerId(CustomerId customerId) {
        return jpaRepository.findByCustomerIdOrderByCreatedAtDesc(customerId.value())
                .stream()
                .map(mapper::toDomain)
                .toList();
    }

    /**
     * Updates a managed JPA entity with the current state of the domain aggregate.
     *
     * Setting {@code version} from the domain object is intentional: it ensures
     * Hibernate's {@code WHERE version = N} clause in the UPDATE reflects the version
     * the use case originally loaded, detecting any concurrent modification that occurred
     * between the domain load and this save call.
     */
    private OrderJpaEntity mergeInto(OrderJpaEntity entity, Order order) {
        entity.setStatus(order.status());
        entity.setPaymentAttempts(order.paymentAttempts());
        entity.setUpdatedAt(order.updatedAt());
        entity.setVersion(order.version());

        Map<String, OrderItemJpaEntity> existingByProductId = entity.getItems().stream()
                .collect(Collectors.toMap(OrderItemJpaEntity::getProductId, i -> i));

        for (OrderItem domainItem : order.items()) {
            OrderItemJpaEntity itemEntity = existingByProductId.get(domainItem.productId());
            if (itemEntity == null) {
                entity.getItems().add(mapper.toItemJpa(domainItem, entity));
            } else {
                itemEntity.setQuantity(domainItem.quantity());
                if (domainItem.unitPrice() != null) {
                    itemEntity.setUnitPriceAmount(domainItem.unitPrice().amount());
                    itemEntity.setUnitPriceCurrency(domainItem.unitPrice().currency());
                }
            }
        }
        return entity;
    }
}
