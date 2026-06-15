package br.com.marketplace.orderservice.domain.model;

import br.com.marketplace.orderservice.domain.exception.InvalidOrderStateException;
import br.com.marketplace.orderservice.domain.model.vo.CustomerId;
import br.com.marketplace.orderservice.domain.model.vo.Money;
import br.com.marketplace.orderservice.domain.model.vo.OrderId;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Aggregate root for the order lifecycle.
 *
 * All state transitions are explicit methods that enforce the FSM:
 *
 *   PENDING → CONFIRMED → PAYMENT_PENDING → PAID
 *                      ↘               ↘
 *                     CANCELLED      CANCELLED (after 3 rejections)
 *
 * The {@code version} field is carried here purely for optimistic locking:
 * it is written back to {@code @Version} on the JPA entity by the persistence
 * mapper, keeping the domain free of any JPA annotation.
 */
public class Order {

    static final int MAX_PAYMENT_ATTEMPTS = 3;

    private final OrderId id;
    private final CustomerId customerId;
    private final List<OrderItem> items;
    private OrderStatus status;
    private int paymentAttempts;
    private final Instant createdAt;
    private Instant updatedAt;
    private int version;

    private Order(OrderId id, CustomerId customerId, List<OrderItem> items,
                  OrderStatus status, int paymentAttempts,
                  Instant createdAt, Instant updatedAt, int version) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.customerId = Objects.requireNonNull(customerId, "customerId must not be null");
        this.items = new ArrayList<>(items);
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.paymentAttempts = paymentAttempts;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");
        this.version = version;
    }

    // ── Factory methods ────────────────────────────────────────────────────────

    public static Order create(CustomerId customerId) {
        Instant now = Instant.now();
        return new Order(OrderId.generate(), customerId, List.of(),
                OrderStatus.PENDING, 0, now, now, 0);
    }

    public static Order reconstitute(OrderId id, CustomerId customerId, List<OrderItem> items,
                                     OrderStatus status, int paymentAttempts,
                                     Instant createdAt, Instant updatedAt, int version) {
        return new Order(id, customerId, items, status, paymentAttempts, createdAt, updatedAt, version);
    }

    // ── Item management ────────────────────────────────────────────────────────

    /**
     * Adds an item to the order, or increments quantity if the product is already present.
     * Prices are NOT set here — they are applied at confirmation time via {@link #applyItemPrice}.
     */
    public void addItem(String productId, String productName, int quantity) {
        requireStatus(OrderStatus.PENDING, "items can only be added to PENDING orders");

        Optional<OrderItem> existing = items.stream()
                .filter(i -> i.productId().equals(productId))
                .findFirst();

        if (existing.isPresent()) {
            existing.get().incrementQuantity(quantity);
        } else {
            items.add(new OrderItem(id, productId, productName, quantity));
        }
        touch();
    }

    /**
     * Sets the current market price on a specific item.
     * Called once per item during the confirmation flow after fetching from Catalog Service.
     */
    public void applyItemPrice(String productId, Money unitPrice) {
        items.stream()
                .filter(i -> i.productId().equals(productId))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Order " + id + " has no item for productId: " + productId))
                .applyPrice(unitPrice);
    }

    // ── State transitions ──────────────────────────────────────────────────────

    /**
     * PENDING → CONFIRMED.
     * Requires at least one item. Prices must be applied before this call.
     */
    public void confirm() {
        requireCanTransitionTo(OrderStatus.CONFIRMED);
        if (items.isEmpty()) {
            throw new InvalidOrderStateException(id, "cannot confirm an order with no items");
        }
        status = OrderStatus.CONFIRMED;
        touch();
    }

    /**
     * CONFIRMED → PAYMENT_PENDING.
     * Triggered when a payment request is sent to the gateway.
     */
    public void startPayment() {
        requireCanTransitionTo(OrderStatus.PAYMENT_PENDING);
        status = OrderStatus.PAYMENT_PENDING;
        touch();
    }

    /**
     * PAYMENT_PENDING → PAID.
     * Triggered by a gateway callback with status APPROVED.
     */
    public void markPaid() {
        requireCanTransitionTo(OrderStatus.PAID);
        status = OrderStatus.PAID;
        touch();
    }

    /**
     * PAYMENT_PENDING → CONFIRMED (if attempts < 3) or CANCELLED (if attempts == 3).
     * Triggered by a gateway callback with status REJECTED.
     * Both targets are valid FSM edges from PAYMENT_PENDING; the business rule
     * (attempt threshold) decides which one is taken at runtime.
     */
    public void rejectPayment() {
        // canTransitionTo(CONFIRMED) is true only from PAYMENT_PENDING, which is exactly
        // when rejection is allowed — it does not matter that the final target may be CANCELLED.
        requireCanTransitionTo(OrderStatus.CONFIRMED);
        paymentAttempts++;
        status = paymentAttempts >= MAX_PAYMENT_ATTEMPTS ? OrderStatus.CANCELLED : OrderStatus.CONFIRMED;
        touch();
    }

    /**
     * PENDING | CONFIRMED → CANCELLED.
     * PAID and PAYMENT_PENDING orders cannot be cancelled through this path.
     */
    public void cancel() {
        if (status == OrderStatus.PAID) {
            throw new InvalidOrderStateException(id, "paid orders cannot be cancelled");
        }
        if (status == OrderStatus.CANCELLED) {
            throw new InvalidOrderStateException(id, "order is already cancelled");
        }
        if (status == OrderStatus.PAYMENT_PENDING) {
            throw new InvalidOrderStateException(id,
                    "orders with pending payment cannot be directly cancelled; wait for the gateway callback");
        }
        status = OrderStatus.CANCELLED;
        touch();
    }

    // ── Queries ───────────────────────────────────────────────────────────────

    public Money totalAmount() {
        return items.stream()
                .map(OrderItem::subtotal)
                .filter(Objects::nonNull)
                .reduce(Money.ZERO_BRL, Money::add);
    }

    public boolean hasReachedMaxPaymentAttempts() {
        return paymentAttempts >= MAX_PAYMENT_ATTEMPTS;
    }

    // ── Accessors ─────────────────────────────────────────────────────────────

    public OrderId id() { return id; }
    public CustomerId customerId() { return customerId; }
    public List<OrderItem> items() { return Collections.unmodifiableList(items); }
    public OrderStatus status() { return status; }
    public int paymentAttempts() { return paymentAttempts; }
    public Instant createdAt() { return createdAt; }
    public Instant updatedAt() { return updatedAt; }
    public int version() { return version; }

    // ── Internals ─────────────────────────────────────────────────────────────

    /**
     * Guards any state transition using the FSM defined in {@link OrderStatus}.
     * Throws if the current status has no edge to {@code next}.
     */
    private void requireCanTransitionTo(OrderStatus next) {
        if (!status.canTransitionTo(next)) {
            throw new InvalidOrderStateException(id,
                    String.format("no allowed transition from %s to %s", status, next));
        }
    }

    /**
     * Point-equality guard used where only one specific source state is valid
     * (e.g. addItem is only allowed in PENDING, regardless of the FSM edges).
     */
    private void requireStatus(OrderStatus expected, String message) {
        if (status != expected) {
            throw new InvalidOrderStateException(id,
                    String.format("current status is %s but %s", status, message));
        }
    }

    private void touch() {
        updatedAt = Instant.now();
    }
}
