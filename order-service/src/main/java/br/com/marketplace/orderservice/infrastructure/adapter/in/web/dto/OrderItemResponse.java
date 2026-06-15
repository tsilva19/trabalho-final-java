package br.com.marketplace.orderservice.infrastructure.adapter.in.web.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "A line item within an order")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record OrderItemResponse(

        @Schema(description = "Catalog product identifier", example = "PROD-42")
        String productId,

        @Schema(description = "Product name snapshotted at add-item time", example = "Tênis Running X500")
        String productName,

        @Schema(description = "Number of units", example = "2")
        int quantity,

        @Schema(description = "Unit price — null while the order is PENDING (applied at confirmation)")
        MoneyResponse unitPrice,

        @Schema(description = "quantity × unitPrice — null while unitPrice is null")
        MoneyResponse subtotal

) {}
