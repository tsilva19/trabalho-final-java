package br.com.marketplace.orderservice.infrastructure.adapter.in.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

@Schema(description = "Payload to initiate a payment for a confirmed order")
public record InitiatePaymentRequest(

        @NotBlank(message = "orderId is required")
        @Pattern(
                regexp = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$",
                message = "orderId must be a valid UUID"
        )
        @Schema(description = "UUID of the confirmed order to pay",
                example = "3fa85f64-5717-4562-b3fc-2c963f66afa6")
        String orderId

) {}
