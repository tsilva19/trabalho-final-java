package br.com.marketplace.orderservice.infrastructure.adapter.in.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;

@Schema(description = "Full representation of an order")
public record OrderResponse(

        @Schema(description = "Order UUID", example = "3fa85f64-5717-4562-b3fc-2c963f66afa6")
        String id,

        @Schema(description = "Customer UUID", example = "550e8400-e29b-41d4-a716-446655440000")
        String customerId,

        @Schema(description = "Current lifecycle state",
                allowableValues = {"PENDING", "CONFIRMED", "PAYMENT_PENDING", "PAID", "CANCELLED"})
        String status,

        @Schema(description = "Line items; empty until the first addItem call")
        List<OrderItemResponse> items,

        @Schema(description = "Sum of all item subtotals; BRL 0.00 while items have no price (PENDING state)")
        MoneyResponse totalAmount,

        @Schema(description = "Number of payment attempts made so far (max 3)", example = "0")
        int paymentAttempts,

        @Schema(description = "Creation timestamp (UTC)")
        Instant createdAt,

        @Schema(description = "Last-modified timestamp (UTC)")
        Instant updatedAt

) {}
