package br.com.marketplace.orderservice.infrastructure.adapter.out.http.dto;

/** Wire DTO for {@code POST /payments} response body. */
public record PaymentGatewayResponse(
        String gatewayPaymentId,
        String status   // "APPROVED" | "REJECTED"
) {}
