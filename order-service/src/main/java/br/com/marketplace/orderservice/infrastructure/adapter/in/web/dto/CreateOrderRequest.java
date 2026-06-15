package br.com.marketplace.orderservice.infrastructure.adapter.in.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

@Schema(description = "Payload to create a new order")
public record CreateOrderRequest(

        @NotBlank(message = "customerId is required")
        @Pattern(
                regexp = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$",
                message = "customerId must be a valid UUID"
        )
        @Schema(description = "UUID of the customer placing the order",
                example = "550e8400-e29b-41d4-a716-446655440000")
        String customerId

) {}
