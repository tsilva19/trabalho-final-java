package br.com.marketplace.orderservice.infrastructure.adapter.out.persistence.mapper;

import br.com.marketplace.orderservice.domain.model.Payment;
import br.com.marketplace.orderservice.domain.model.vo.Money;
import br.com.marketplace.orderservice.domain.model.vo.OrderId;
import br.com.marketplace.orderservice.domain.model.vo.PaymentId;
import br.com.marketplace.orderservice.infrastructure.adapter.out.persistence.entity.PaymentJpaEntity;
import org.springframework.stereotype.Component;

@Component
public class PaymentPersistenceMapper {

    // ── Domain → JPA ──────────────────────────────────────────────────────────

    public PaymentJpaEntity toJpa(Payment payment) {
        PaymentJpaEntity entity = new PaymentJpaEntity();
        entity.setId(payment.id().value());
        entity.setOrderId(payment.orderId().value());
        entity.setAmount(payment.amount().amount());
        entity.setCurrency(payment.amount().currency());
        entity.setStatus(payment.status());
        entity.setGatewayPaymentId(payment.gatewayPaymentId());
        entity.setCreatedAt(payment.createdAt());
        entity.setUpdatedAt(payment.updatedAt());
        entity.setVersion(payment.version());
        return entity;
    }

    // ── JPA → Domain ──────────────────────────────────────────────────────────

    public Payment toDomain(PaymentJpaEntity entity) {
        return Payment.reconstitute(
                PaymentId.of(entity.getId()),
                OrderId.of(entity.getOrderId()),
                Money.of(entity.getAmount(), entity.getCurrency()),
                entity.getStatus(),
                entity.getGatewayPaymentId(),
                entity.getCreatedAt(),
                entity.getUpdatedAt(),
                entity.getVersion()
        );
    }
}
