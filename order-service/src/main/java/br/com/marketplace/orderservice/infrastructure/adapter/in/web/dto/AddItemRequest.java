package br.com.marketplace.orderservice.infrastructure.adapter.in.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

@Schema(description = "Payload to add a product to a pending order")
public record AddItemRequest(

        @NotBlank(message = "productId is required")
        @Schema(description = "Catalog product identifier", example = "PROD-42")
        String productId,

        @NotBlank(message = "productName is required")
        @Size(max = 500, message = "productName must not exceed 500 characters")
        @Schema(description = "Human-readable product name", example = "Tênis Running X500")
        String productName,

        @Positive(message = "quantity must be at least 1")
        @Schema(description = "Number of units to add (or increment if already present)",
                example = "2", minimum = "1")
        int quantity

) {}
