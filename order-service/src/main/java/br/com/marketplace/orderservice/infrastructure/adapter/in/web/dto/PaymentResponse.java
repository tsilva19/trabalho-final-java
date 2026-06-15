package br.com.marketplace.orderservice.infrastructure.adapter.in.web.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

@Schema(description = "Snapshot of a payment attempt")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PaymentResponse(

        @Schema(description = "Payment UUID", example = "9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d")
        String id,

        @Schema(description = "UUID of the order this payment belongs to",
                example = "3fa85f64-5717-4562-b3fc-2c963f66afa6")
        String orderId,

        @Schema(description = "Amount charged to the gateway")
        MoneyResponse amount,

        @Schema(description = "Current payment state",
                allowableValues = {"PENDING", "APPROVED", "REJECTED"})
        String status,

        @Schema(description = "Gateway-assigned reference — null until the gateway responds",
                example = "GW-20240613-00042")
        String gatewayPaymentId,

        @Schema(description = "Creation timestamp (UTC)")
        Instant createdAt,

        @Schema(description = "Last-modified timestamp (UTC)")
        Instant updatedAt

) {}
