package br.com.marketplace.orderservice.infrastructure.adapter.out.persistence.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * JPA entity for {@code order_items}.
 *
 * The surrogate {@code id} (generated UUID) is a JPA artifact only — the domain
 * model identifies items by {@code (orderId, productId)} and carries no surrogate key.
 * This entity has no {@code @Version} because it is exclusively managed through the
 * {@link OrderJpaEntity} aggregate root (cascade from {@code orders}).
 */
@Entity
@Table(name = "order_items")
public class OrderItemJpaEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(columnDefinition = "uuid", updatable = false, nullable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false, updatable = false)
    private OrderJpaEntity order;

    @Column(name = "product_id", nullable = false, updatable = false)
    private String productId;

    @Column(name = "product_name", nullable = false, length = 500)
    private String productName;

    @Column(nullable = false)
    private int quantity;

    /**
     * NULL while order is PENDING; populated by {@code ConfirmOrderService} after
     * fetching the current price from the Catalog Service.
     */
    @Column(name = "unit_price_amount", precision = 19, scale = 2)
    private BigDecimal unitPriceAmount;

    @Column(name = "unit_price_currency", length = 3)
    private String unitPriceCurrency;

    // ── Getters / setters ──────────────────────────────────────────────────────

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }

    public OrderJpaEntity getOrder() { return order; }
    public void setOrder(OrderJpaEntity order) { this.order = order; }

    public String getProductId() { return productId; }
    public void setProductId(String productId) { this.productId = productId; }

    public String getProductName() { return productName; }
    public void setProductName(String productName) { this.productName = productName; }

    public int getQuantity() { return quantity; }
    public void setQuantity(int quantity) { this.quantity = quantity; }

    public BigDecimal getUnitPriceAmount() { return unitPriceAmount; }
    public void setUnitPriceAmount(BigDecimal unitPriceAmount) { this.unitPriceAmount = unitPriceAmount; }

    public String getUnitPriceCurrency() { return unitPriceCurrency; }
    public void setUnitPriceCurrency(String unitPriceCurrency) { this.unitPriceCurrency = unitPriceCurrency; }
}
