package br.com.marketplace.orderservice.infrastructure.adapter.out.http.dto;

/** Wire DTO for {@code POST /notifications} request body. */
public record NotificationRequest(
        String type,        // "ORDER_PAID" | "ORDER_CANCELLED"
        String customerId,
        String orderId
) {}
