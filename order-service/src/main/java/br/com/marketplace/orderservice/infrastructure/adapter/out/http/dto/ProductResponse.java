package br.com.marketplace.orderservice.infrastructure.adapter.out.http.dto;

import java.math.BigDecimal;

/** Wire DTO for {@code GET /products/{id}}. */
public record ProductResponse(
        String id,
        String name,
        String status,  // "AVAILABLE" | "UNAVAILABLE"
        Price price
) {
    public record Price(BigDecimal amount, String currency) {}
}
