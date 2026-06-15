package br.com.marketplace.orderservice.infrastructure.adapter.in.web;

import br.com.marketplace.orderservice.domain.model.Payment;
import br.com.marketplace.orderservice.domain.model.PaymentStatus;
import br.com.marketplace.orderservice.domain.model.vo.OrderId;
import br.com.marketplace.orderservice.domain.model.vo.PaymentId;
import br.com.marketplace.orderservice.domain.port.in.GetPaymentUseCase;
import br.com.marketplace.orderservice.domain.port.in.InitiatePaymentUseCase;
import br.com.marketplace.orderservice.domain.port.in.ProcessPaymentCallbackUseCase;
import br.com.marketplace.orderservice.infrastructure.adapter.in.web.dto.InitiatePaymentRequest;
import br.com.marketplace.orderservice.infrastructure.adapter.in.web.dto.PaymentCallbackRequest;
import br.com.marketplace.orderservice.infrastructure.adapter.in.web.dto.PaymentResponse;
import br.com.marketplace.orderservice.infrastructure.adapter.in.web.mapper.PaymentWebMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;

@RestController
@RequestMapping("/api/v1/payments")
@Tag(name = "Payments", description = "Payment initiation and gateway callback processing")
@SecurityRequirement(name = "bearer-jwt")
public class PaymentController {

    private final InitiatePaymentUseCase initiatePaymentUseCase;
    private final GetPaymentUseCase getPaymentUseCase;
    private final ProcessPaymentCallbackUseCase processPaymentCallbackUseCase;
    private final PaymentWebMapper mapper;

    public PaymentController(
            InitiatePaymentUseCase initiatePaymentUseCase,
            GetPaymentUseCase getPaymentUseCase,
            ProcessPaymentCallbackUseCase processPaymentCallbackUseCase,
            PaymentWebMapper mapper) {
        this.initiatePaymentUseCase = initiatePaymentUseCase;
        this.getPaymentUseCase = getPaymentUseCase;
        this.processPaymentCallbackUseCase = processPaymentCallbackUseCase;
        this.mapper = mapper;
    }

    @PostMapping
    @Operation(
            summary = "Initiate payment for a confirmed order",
            description = "Sends a payment request to the external gateway. "
                    + "Transitions the order from CONFIRMED to PAYMENT_PENDING. "
                    + "Idempotent via Idempotency-Key header — repeated calls return the same Payment."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Payment initiated",
                    headers = @Header(name = "Location", description = "URI of the created payment"),
                    content = @Content(schema = @Schema(implementation = PaymentResponse.class))),
            @ApiResponse(responseCode = "400", description = "Validation error", content = @Content),
            @ApiResponse(responseCode = "404", description = "Order not found", content = @Content),
            @ApiResponse(responseCode = "409", description = "Order is not in CONFIRMED state", content = @Content),
            @ApiResponse(responseCode = "502", description = "Payment gateway unavailable", content = @Content)
    })
    public ResponseEntity<PaymentResponse> initiatePayment(
            @Valid @RequestBody InitiatePaymentRequest request,
            @Parameter(
                    description = "Client-generated idempotency key (UUID recommended). "
                            + "Repeated requests with the same key return the cached Payment.",
                    required = true,
                    example = "7d3e4f60-1234-4abc-8def-000000000002"
            )
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            UriComponentsBuilder uriBuilder) {

        Payment payment = initiatePaymentUseCase.initiatePayment(
                new InitiatePaymentUseCase.Command(OrderId.of(request.orderId()), idempotencyKey));

        URI location = uriBuilder.path("/api/v1/payments/{id}")
                .buildAndExpand(payment.id().value())
                .toUri();

        return ResponseEntity.created(location).body(mapper.toResponse(payment));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a payment by ID")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Payment found",
                    content = @Content(schema = @Schema(implementation = PaymentResponse.class))),
            @ApiResponse(responseCode = "404", description = "Payment not found", content = @Content)
    })
    public ResponseEntity<PaymentResponse> getPayment(
            @Parameter(description = "Payment UUID") @PathVariable String id) {

        Payment payment = getPaymentUseCase.getPayment(PaymentId.of(id));
        return ResponseEntity.ok(mapper.toResponse(payment));
    }

    @PostMapping("/{id}/callback")
    @Operation(
            summary = "Process gateway payment callback",
            description = "Receives the asynchronous result (APPROVED or REJECTED) from the payment gateway. "
                    + "APPROVED → order transitions to PAID. "
                    + "REJECTED → order returns to CONFIRMED for a new attempt, or is CANCELLED after 3 rejections. "
                    + "Idempotent via Idempotency-Key header."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Callback processed successfully"),
            @ApiResponse(responseCode = "400", description = "Validation error", content = @Content),
            @ApiResponse(responseCode = "404", description = "Payment not found", content = @Content),
            @ApiResponse(responseCode = "409", description = "Payment is already in a terminal state", content = @Content)
    })
    public ResponseEntity<Void> processCallback(
            @Parameter(description = "Payment UUID") @PathVariable String id,
            @Valid @RequestBody PaymentCallbackRequest request,
            @Parameter(
                    description = "Client-generated idempotency key to guard against duplicate deliveries.",
                    required = true,
                    example = "7d3e4f60-1234-4abc-8def-000000000003"
            )
            @RequestHeader("Idempotency-Key") String idempotencyKey) {

        processPaymentCallbackUseCase.processCallback(new ProcessPaymentCallbackUseCase.Command(
                PaymentId.of(id),
                request.gatewayPaymentId(),
                PaymentStatus.valueOf(request.status()),
                idempotencyKey
        ));

        return ResponseEntity.noContent().build();
    }
}
