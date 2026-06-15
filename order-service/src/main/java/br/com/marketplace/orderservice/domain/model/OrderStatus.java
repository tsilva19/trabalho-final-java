package br.com.marketplace.orderservice.domain.model;

import java.util.Set;

/**
 * FSM for the order lifecycle.
 *
 * <pre>
 * PENDING ──► CONFIRMED ──► PAYMENT_PENDING ──► PAID
 *          ↘            ↘                  ↘
 *         CANCELLED   CANCELLED          CANCELLED (3rd rejection)
 * </pre>
 *
 * {@code canTransitionTo()} encodes every structural edge of the graph.
 * Business rules that further restrict transitions (e.g. "PAYMENT_PENDING
 * cannot be cancelled directly — only via gateway callback") live in the
 * {@code Order} aggregate, not here.
 */
public enum OrderStatus {
    PENDING,
    CONFIRMED,
    PAYMENT_PENDING,
    PAID,
    CANCELLED;

    private Set<OrderStatus> allowedTransitions;

    // Static block runs after every constant is initialised,
    // so forward references (e.g. CONFIRMED inside PENDING's set) are safe.
    static {
        PENDING.allowedTransitions         = Set.of(CONFIRMED, CANCELLED);
        CONFIRMED.allowedTransitions       = Set.of(PAYMENT_PENDING, CANCELLED);
        PAYMENT_PENDING.allowedTransitions = Set.of(PAID, CONFIRMED, CANCELLED);
        PAID.allowedTransitions            = Set.of();
        CANCELLED.allowedTransitions       = Set.of();
    }

    /** Returns {@code true} if moving from {@code this} to {@code next} is a valid FSM edge. */
    public boolean canTransitionTo(OrderStatus next) {
        return allowedTransitions.contains(next);
    }

    /** All states reachable in a single step from {@code this}. */
    public Set<OrderStatus> allowedTransitions() {
        return allowedTransitions;
    }

    public boolean isTerminal() {
        return this == PAID || this == CANCELLED;
    }

    public boolean isActive() {
        return this == PENDING || this == CONFIRMED || this == PAYMENT_PENDING;
    }
}
