package br.com.marketplace.orderservice.application.usecase;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

/**
 * Centralises all custom business metrics for orders and payments.
 *
 * Counters with low-cardinality tags (reason, source) are created lazily via
 * Counter.builder(...).register(registry) — the registry caches by (name + tags),
 * so repeated calls are safe and allocation-free after the first call.
 *
 * High-cardinality identifiers (orderId, customerId) are deliberately excluded
 * from tags to avoid Prometheus cardinality explosion.
 */
@Component
class OrderMetrics {

    // ── Metric names ──────────────────────────────────────────────────────────
    private static final String ORDERS_CREATED           = "orders.created.total";
    private static final String ORDERS_CONFIRMED         = "orders.confirmed.total";
    private static final String ORDERS_CANCELLED         = "orders.cancelled.total";
    private static final String PAYMENTS_INITIATED       = "payments.initiated.total";
    private static final String PAYMENTS_APPROVED        = "payments.approved.total";
    private static final String PAYMENTS_REJECTED        = "payments.rejected.total";

    // ── Tag keys ──────────────────────────────────────────────────────────────
    private static final String TAG_REASON = "reason";
    private static final String TAG_SOURCE = "source";

    private final MeterRegistry registry;

    // Pre-registered counters (no tags)
    private final Counter ordersCreated;
    private final Counter ordersConfirmed;
    private final Counter paymentsInitiated;

    // Pre-registered timers
    final Timer orderCreationTimer;
    final Timer paymentInitiationTimer;

    OrderMetrics(MeterRegistry registry) {
        this.registry = registry;

        ordersCreated = Counter.builder(ORDERS_CREATED)
                .description("Total orders successfully created")
                .register(registry);

        ordersConfirmed = Counter.builder(ORDERS_CONFIRMED)
                .description("Total orders confirmed")
                .register(registry);

        paymentsInitiated = Counter.builder(PAYMENTS_INITIATED)
                .description("Total new payment attempts dispatched to the gateway")
                .register(registry);

        orderCreationTimer = Timer.builder("orders.creation.seconds")
                .description("End-to-end latency of order creation including customer validation")
                .publishPercentileHistogram()
                .register(registry);

        paymentInitiationTimer = Timer.builder("payments.initiation.seconds")
                .description("End-to-end latency of payment initiation including gateway round-trip")
                .publishPercentileHistogram()
                .register(registry);
    }

    // ── Orders ────────────────────────────────────────────────────────────────

    void recordOrderCreated() {
        ordersCreated.increment();
    }

    void recordOrderConfirmed() {
        ordersConfirmed.increment();
    }

    /**
     * @param reason "user_requested" | "payment_exhausted"
     */
    void recordOrderCancelled(String reason) {
        Counter.builder(ORDERS_CANCELLED)
                .description("Total orders cancelled")
                .tag(TAG_REASON, reason)
                .register(registry)
                .increment();
    }

    // ── Payments ──────────────────────────────────────────────────────────────

    void recordPaymentInitiated() {
        paymentsInitiated.increment();
    }

    /**
     * @param source "gateway" (synchronous response) | "callback" (async webhook)
     */
    void recordPaymentApproved(String source) {
        Counter.builder(PAYMENTS_APPROVED)
                .description("Total payments approved")
                .tag(TAG_SOURCE, source)
                .register(registry)
                .increment();
    }

    /**
     * @param source "gateway" (synchronous response) | "callback" (async webhook)
     */
    void recordPaymentRejected(String source) {
        Counter.builder(PAYMENTS_REJECTED)
                .description("Total payments rejected")
                .tag(TAG_SOURCE, source)
                .register(registry)
                .increment();
    }

    // ── Timers ────────────────────────────────────────────────────────────────

    Timer.Sample startTimer() {
        return Timer.start();
    }
}
