package br.com.marketplace.orderservice.infrastructure.adapter.out.http.dto;

import java.math.BigDecimal;

/** Wire DTO for {@code POST /payments} request body. */
public record PaymentGatewayRequest(
        String orderId,
        BigDecimal amount,
        String currency
) {}
