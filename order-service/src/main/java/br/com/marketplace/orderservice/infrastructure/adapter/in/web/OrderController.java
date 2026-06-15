package br.com.marketplace.orderservice.infrastructure.adapter.in.web;

import br.com.marketplace.orderservice.domain.model.Order;
import br.com.marketplace.orderservice.domain.model.vo.CustomerId;
import br.com.marketplace.orderservice.domain.model.vo.OrderId;
import br.com.marketplace.orderservice.domain.port.in.AddItemToOrderUseCase;
import br.com.marketplace.orderservice.domain.port.in.CancelOrderUseCase;
import br.com.marketplace.orderservice.domain.port.in.ConfirmOrderUseCase;
import br.com.marketplace.orderservice.domain.port.in.CreateOrderUseCase;
import br.com.marketplace.orderservice.domain.port.in.GetOrderUseCase;
import br.com.marketplace.orderservice.domain.port.in.ListOrdersByCustomerUseCase;
import br.com.marketplace.orderservice.infrastructure.adapter.in.web.dto.AddItemRequest;
import br.com.marketplace.orderservice.infrastructure.adapter.in.web.dto.CreateOrderRequest;
import br.com.marketplace.orderservice.infrastructure.adapter.in.web.dto.OrderResponse;
import br.com.marketplace.orderservice.infrastructure.adapter.in.web.mapper.OrderWebMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/v1/orders")
@Tag(name = "Orders", description = "Order lifecycle management")
@SecurityRequirement(name = "bearer-jwt")
public class OrderController {

    private final CreateOrderUseCase createOrderUseCase;
    private final AddItemToOrderUseCase addItemToOrderUseCase;
    private final ConfirmOrderUseCase confirmOrderUseCase;
    private final CancelOrderUseCase cancelOrderUseCase;
    private final GetOrderUseCase getOrderUseCase;
    private final ListOrdersByCustomerUseCase listOrdersByCustomerUseCase;
    private final OrderWebMapper mapper;

    public OrderController(
            CreateOrderUseCase createOrderUseCase,
            AddItemToOrderUseCase addItemToOrderUseCase,
            ConfirmOrderUseCase confirmOrderUseCase,
            CancelOrderUseCase cancelOrderUseCase,
            GetOrderUseCase getOrderUseCase,
            ListOrdersByCustomerUseCase listOrdersByCustomerUseCase,
            OrderWebMapper mapper) {
        this.createOrderUseCase = createOrderUseCase;
        this.addItemToOrderUseCase = addItemToOrderUseCase;
        this.confirmOrderUseCase = confirmOrderUseCase;
        this.cancelOrderUseCase = cancelOrderUseCase;
        this.getOrderUseCase = getOrderUseCase;
        this.listOrdersByCustomerUseCase = listOrdersByCustomerUseCase;
        this.mapper = mapper;
    }

    @PostMapping
    @Operation(
            summary = "Create a new order",
            description = "Creates a new order in PENDING state for an active customer with no existing active order."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Order created",
                    headers = @Header(name = "Location", description = "URI of the created order"),
                    content = @Content(schema = @Schema(implementation = OrderResponse.class))),
            @ApiResponse(responseCode = "400", description = "Validation error", content = @Content),
            @ApiResponse(responseCode = "404", description = "Customer not found", content = @Content),
            @ApiResponse(responseCode = "409", description = "Customer already has an active order", content = @Content),
            @ApiResponse(responseCode = "422", description = "Customer is blocked", content = @Content)
    })
    public ResponseEntity<OrderResponse> createOrder(
            @Valid @RequestBody CreateOrderRequest request,
            UriComponentsBuilder uriBuilder) {

        Order order = createOrderUseCase.createOrder(
                new CreateOrderUseCase.Command(CustomerId.of(request.customerId())));

        URI location = uriBuilder.path("/api/v1/orders/{id}")
                .buildAndExpand(order.id().value())
                .toUri();

        return ResponseEntity.created(location).body(mapper.toResponse(order));
    }

    @PostMapping("/{id}/items")
    @Operation(
            summary = "Add an item to a pending order",
            description = "Adds a product to the order. If the same productId already exists the quantity is incremented."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Item added",
                    content = @Content(schema = @Schema(implementation = OrderResponse.class))),
            @ApiResponse(responseCode = "400", description = "Validation error", content = @Content),
            @ApiResponse(responseCode = "404", description = "Order not found", content = @Content),
            @ApiResponse(responseCode = "409", description = "Order is not in PENDING state", content = @Content)
    })
    public ResponseEntity<OrderResponse> addItem(
            @Parameter(description = "Order UUID") @PathVariable String id,
            @Valid @RequestBody AddItemRequest request) {

        Order order = addItemToOrderUseCase.addItem(new AddItemToOrderUseCase.Command(
                OrderId.of(id),
                request.productId(),
                request.productName(),
                request.quantity()
        ));

        return ResponseEntity.ok(mapper.toResponse(order));
    }

    @PostMapping("/{id}/confirm")
    @Operation(
            summary = "Confirm a pending order",
            description = "Transitions the order from PENDING to CONFIRMED. "
                    + "Fetches current product prices from the catalog. Idempotent via Idempotency-Key header."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Order confirmed",
                    content = @Content(schema = @Schema(implementation = OrderResponse.class))),
            @ApiResponse(responseCode = "400", description = "Validation error or missing items", content = @Content),
            @ApiResponse(responseCode = "404", description = "Order not found", content = @Content),
            @ApiResponse(responseCode = "409", description = "Order is not in PENDING state", content = @Content),
            @ApiResponse(responseCode = "422", description = "Product unavailable", content = @Content)
    })
    public ResponseEntity<OrderResponse> confirmOrder(
            @Parameter(description = "Order UUID") @PathVariable String id,
            @Parameter(
                    description = "Client-generated idempotency key (UUID recommended). "
                            + "Repeated requests with the same key return the cached result.",
                    required = true,
                    example = "7d3e4f60-1234-4abc-8def-000000000001"
            )
            @RequestHeader("Idempotency-Key") String idempotencyKey) {

        Order order = confirmOrderUseCase.confirmOrder(
                new ConfirmOrderUseCase.Command(OrderId.of(id), idempotencyKey));

        return ResponseEntity.ok(mapper.toResponse(order));
    }

    @DeleteMapping("/{id}")
    @Operation(
            summary = "Cancel an order",
            description = "Cancels an order in PENDING or CONFIRMED state. Idempotent: cancelling an already-cancelled order is a no-op."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Order cancelled (or already cancelled)",
                    content = @Content(schema = @Schema(implementation = OrderResponse.class))),
            @ApiResponse(responseCode = "404", description = "Order not found", content = @Content),
            @ApiResponse(responseCode = "409", description = "Order cannot be cancelled in its current state", content = @Content)
    })
    public ResponseEntity<OrderResponse> cancelOrder(
            @Parameter(description = "Order UUID") @PathVariable String id) {

        Order order = cancelOrderUseCase.cancelOrder(
                new CancelOrderUseCase.Command(OrderId.of(id)));

        return ResponseEntity.ok(mapper.toResponse(order));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get an order by ID")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Order found",
                    content = @Content(schema = @Schema(implementation = OrderResponse.class))),
            @ApiResponse(responseCode = "404", description = "Order not found", content = @Content)
    })
    public ResponseEntity<OrderResponse> getOrder(
            @Parameter(description = "Order UUID") @PathVariable String id) {

        Order order = getOrderUseCase.getOrder(OrderId.of(id));
        return ResponseEntity.ok(mapper.toResponse(order));
    }

    @GetMapping
    @Operation(
            summary = "List orders by customer",
            description = "Returns all orders for the given customer UUID in descending creation order. "
                    + "Returns an empty array when the customer has no orders."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "List of orders (may be empty)",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = OrderResponse.class))))
    })
    public ResponseEntity<List<OrderResponse>> listByCustomer(
            @Parameter(description = "Customer UUID", required = true,
                    example = "550e8400-e29b-41d4-a716-446655440000")
            @RequestParam String customerId) {

        List<OrderResponse> responses = listOrdersByCustomerUseCase
                .listByCustomer(CustomerId.of(customerId))
                .stream()
                .map(mapper::toResponse)
                .toList();

        return ResponseEntity.ok(responses);
    }
}
