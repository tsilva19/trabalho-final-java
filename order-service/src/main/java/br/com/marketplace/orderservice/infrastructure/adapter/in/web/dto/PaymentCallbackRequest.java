package br.com.marketplace.orderservice.infrastructure.adapter.in.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

@Schema(description = "Asynchronous callback delivered by the payment gateway")
public record PaymentCallbackRequest(

        @NotBlank(message = "gatewayPaymentId is required")
        @Schema(description = "Gateway-assigned payment reference",
                example = "GW-20240613-00042")
        String gatewayPaymentId,

        @NotBlank(message = "status is required")
        @Pattern(
                regexp = "^(APPROVED|REJECTED)$",
                message = "status must be APPROVED or REJECTED"
        )
        @Schema(description = "Final status returned by the gateway",
                allowableValues = {"APPROVED", "REJECTED"},
                example = "APPROVED")
        String status

) {}
