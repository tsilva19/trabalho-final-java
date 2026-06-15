package br.com.marketplace.orderservice.infrastructure.adapter.out.persistence;

import br.com.marketplace.orderservice.domain.model.Payment;
import br.com.marketplace.orderservice.domain.model.PaymentStatus;
import br.com.marketplace.orderservice.domain.model.vo.OrderId;
import br.com.marketplace.orderservice.domain.model.vo.PaymentId;
import br.com.marketplace.orderservice.domain.port.out.PaymentRepository;
import br.com.marketplace.orderservice.infrastructure.adapter.out.persistence.entity.PaymentJpaEntity;
import br.com.marketplace.orderservice.infrastructure.adapter.out.persistence.mapper.PaymentPersistenceMapper;
import br.com.marketplace.orderservice.infrastructure.adapter.out.persistence.repository.PaymentJpaRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Component
class PaymentPersistenceAdapter implements PaymentRepository {

    private final PaymentJpaRepository jpaRepository;
    private final PaymentPersistenceMapper mapper;

    PaymentPersistenceAdapter(PaymentJpaRepository jpaRepository, PaymentPersistenceMapper mapper) {
        this.jpaRepository = jpaRepository;
        this.mapper = mapper;
    }

    @Override
    @Transactional
    public Payment save(Payment payment) {
        PaymentJpaEntity entity = jpaRepository.findById(payment.id().value())
                .map(existing -> mergeInto(existing, payment))
                .orElseGet(() -> mapper.toJpa(payment));
        return mapper.toDomain(jpaRepository.save(entity));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Payment> findById(PaymentId id) {
        return jpaRepository.findById(id.value()).map(mapper::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Payment> findPendingByOrderId(OrderId orderId) {
        return jpaRepository.findByOrderIdAndStatus(orderId.value(), PaymentStatus.PENDING)
                .map(mapper::toDomain);
    }

    /**
     * Merges mutable payment state into the managed JPA entity.
     * {@code version} from the domain is set so that Hibernate's optimistic lock check
     * catches duplicate callback processing (two concurrent callbacks for the same payment).
     */
    private PaymentJpaEntity mergeInto(PaymentJpaEntity entity, Payment payment) {
        entity.setStatus(payment.status());
        entity.setGatewayPaymentId(payment.gatewayPaymentId());
        entity.setUpdatedAt(payment.updatedAt());
        entity.setVersion(payment.version());
        return entity;
    }
}
