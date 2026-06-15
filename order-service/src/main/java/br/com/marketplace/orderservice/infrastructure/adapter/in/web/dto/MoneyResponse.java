package br.com.marketplace.orderservice.infrastructure.adapter.in.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

@Schema(description = "Monetary value with currency")
public record MoneyResponse(

        @Schema(description = "Amount with two decimal places", example = "199.90")
        BigDecimal amount,

        @Schema(description = "ISO 4217 currency code", example = "BRL")
        String currency

) {}
