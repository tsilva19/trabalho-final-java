package br.com.marketplace.orderservice.domain.model;

import br.com.marketplace.orderservice.domain.model.vo.Money;
import br.com.marketplace.orderservice.domain.model.vo.OrderId;
import br.com.marketplace.orderservice.domain.model.vo.PaymentId;

import java.time.Instant;
import java.util.Objects;

/**
 * Aggregate root for a single payment attempt against an order.
 *
 * One Payment is created per attempt (up to {@link Order#MAX_PAYMENT_ATTEMPTS}).
 * The lifecycle mirrors the gateway interaction:
 *
 *   PENDING → APPROVED  (via approve())
 *           → REJECTED  (via reject())
 *
 * The {@code version} field supports optimistic locking in the JPA layer,
 * guarding against duplicate callback processing (idempotency invariant).
 */
public class Payment {

    private final PaymentId id;
    private final OrderId orderId;
    private final Money amount;
    private PaymentStatus status;
    private String gatewayPaymentId;   // null until the gateway responds
    private final Instant createdAt;
    private Instant updatedAt;
    private int version;

    private Payment(PaymentId id, OrderId orderId, Money amount,
                    PaymentStatus status, String gatewayPaymentId,
                    Instant createdAt, Instant updatedAt, int version) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.orderId = Objects.requireNonNull(orderId, "orderId must not be null");
        this.amount = Objects.requireNonNull(amount, "amount must not be null");
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.gatewayPaymentId = gatewayPaymentId;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");
        this.version = version;
    }

    // ── Factory methods ────────────────────────────────────────────────────────

    public static Payment create(OrderId orderId, Money amount) {
        Instant now = Instant.now();
        return new Payment(PaymentId.generate(), orderId, amount,
                PaymentStatus.PENDING, null, now, now, 0);
    }

    public static Payment reconstitute(PaymentId id, OrderId orderId, Money amount,
                                       PaymentStatus status, String gatewayPaymentId,
                                       Instant createdAt, Instant updatedAt, int version) {
        return new Payment(id, orderId, amount, status, gatewayPaymentId, createdAt, updatedAt, version);
    }

    // ── State transitions ──────────────────────────────────────────────────────

    /**
     * Records a successful gateway approval.
     * The caller is responsible for subsequently calling {@link Order#markPaid()}.
     */
    public void approve(String gatewayPaymentId) {
        requireCanTransitionTo(PaymentStatus.APPROVED);
        this.gatewayPaymentId = Objects.requireNonNull(gatewayPaymentId, "gatewayPaymentId must not be null");
        this.status = PaymentStatus.APPROVED;
        touch();
    }

    /**
     * Records a gateway rejection.
     * The caller is responsible for subsequently calling {@link Order#rejectPayment()}.
     */
    public void reject(String gatewayPaymentId) {
        requireCanTransitionTo(PaymentStatus.REJECTED);
        this.gatewayPaymentId = Objects.requireNonNull(gatewayPaymentId, "gatewayPaymentId must not be null");
        this.status = PaymentStatus.REJECTED;
        touch();
    }

    // ── Accessors ─────────────────────────────────────────────────────────────

    public PaymentId id() { return id; }
    public OrderId orderId() { return orderId; }
    public Money amount() { return amount; }
    public PaymentStatus status() { return status; }
    public String gatewayPaymentId() { return gatewayPaymentId; }
    public Instant createdAt() { return createdAt; }
    public Instant updatedAt() { return updatedAt; }
    public int version() { return version; }

    // ── Internals ─────────────────────────────────────────────────────────────

    private void requireCanTransitionTo(PaymentStatus next) {
        if (!status.canTransitionTo(next)) {
            throw new IllegalStateException(String.format(
                    "Payment %s: no allowed transition from %s to %s", id, status, next));
        }
    }

    private void touch() {
        updatedAt = Instant.now();
    }
}
