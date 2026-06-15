package br.com.marketplace.orderservice.infrastructure.adapter.in.web.mapper;

import br.com.marketplace.orderservice.domain.model.Payment;
import br.com.marketplace.orderservice.infrastructure.adapter.in.web.dto.MoneyResponse;
import br.com.marketplace.orderservice.infrastructure.adapter.in.web.dto.PaymentResponse;
import org.springframework.stereotype.Component;

@Component
public class PaymentWebMapper {

    public PaymentResponse toResponse(Payment payment) {
        return new PaymentResponse(
                payment.id().value().toString(),
                payment.orderId().value().toString(),
                new MoneyResponse(payment.amount().amount(), payment.amount().currency()),
                payment.status().name(),
                payment.gatewayPaymentId(),
                payment.createdAt(),
                payment.updatedAt()
        );
    }
}
