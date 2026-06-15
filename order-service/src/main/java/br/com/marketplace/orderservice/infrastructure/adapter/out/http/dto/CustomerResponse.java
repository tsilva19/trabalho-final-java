package br.com.marketplace.orderservice.infrastructure.adapter.out.http.dto;

/** Wire DTO for {@code GET /customers/{id}}. */
public record CustomerResponse(
        String id,
        String name,
        String email,
        String status   // "ACTIVE" | "BLOCKED"
) {}
