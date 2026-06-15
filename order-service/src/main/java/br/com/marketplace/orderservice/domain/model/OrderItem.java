package br.com.marketplace.orderservice.domain.model;

import br.com.marketplace.orderservice.domain.model.vo.Money;
import br.com.marketplace.orderservice.domain.model.vo.OrderId;

import java.util.Objects;

/**
 * Entity within the Order aggregate. Identity is (orderId, productId).
 *
 * Constructors and mutation methods are package-private so only {@link Order}
 * can create or modify items, preserving aggregate-boundary invariants.
 * The public {@code reconstitute} factory is the sole escape hatch for the
 * persistence mapper to restore state from the database.
 */
public class OrderItem {

    private final OrderId orderId;
    private final String productId;
    private final String productName;
    private int quantity;
    private Money unitPrice;   // null until Order.applyItemPrice() is called at confirmation

    OrderItem(OrderId orderId, String productId, String productName, int quantity) {
        this.orderId = Objects.requireNonNull(orderId, "orderId must not be null");
        this.productId = Objects.requireNonNull(productId, "productId must not be null");
        this.productName = Objects.requireNonNull(productName, "productName must not be null");
        if (quantity <= 0) {
            throw new IllegalArgumentException("Quantity must be positive, got: " + quantity);
        }
        this.quantity = quantity;
    }

    public static OrderItem reconstitute(OrderId orderId, String productId, String productName,
                                         int quantity, Money unitPrice) {
        OrderItem item = new OrderItem(orderId, productId, productName, quantity);
        item.unitPrice = unitPrice;
        return item;
    }

    void incrementQuantity(int delta) {
        if (delta <= 0) {
            throw new IllegalArgumentException("Quantity delta must be positive, got: " + delta);
        }
        this.quantity += delta;
    }

    void applyPrice(Money unitPrice) {
        this.unitPrice = Objects.requireNonNull(unitPrice, "unitPrice must not be null");
    }

    public Money subtotal() {
        return unitPrice == null ? null : unitPrice.multiply(quantity);
    }

    public OrderId orderId() { return orderId; }
    public String productId() { return productId; }
    public String productName() { return productName; }
    public int quantity() { return quantity; }
    public Money unitPrice() { return unitPrice; }
}
