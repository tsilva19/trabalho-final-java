package br.com.marketplace.orderservice.domain.model;

import java.util.Set;

/**
 * FSM for a single payment attempt.
 *
 * <pre>
 * PENDING ──► APPROVED
 *          ↘
 *           REJECTED
 * </pre>
 *
 * Both {@code APPROVED} and {@code REJECTED} are terminal: no further
 * transitions are allowed, guarding against duplicate callback processing.
 */
public enum PaymentStatus {
    PENDING,
    APPROVED,
    REJECTED;

    private Set<PaymentStatus> allowedTransitions;

    static {
        PENDING.allowedTransitions  = Set.of(APPROVED, REJECTED);
        APPROVED.allowedTransitions = Set.of();
        REJECTED.allowedTransitions = Set.of();
    }

    /** Returns {@code true} if moving from {@code this} to {@code next} is a valid FSM edge. */
    public boolean canTransitionTo(PaymentStatus next) {
        return allowedTransitions.contains(next);
    }

    /** All states reachable in a single step from {@code this}. */
    public Set<PaymentStatus> allowedTransitions() {
        return allowedTransitions;
    }

    public boolean isTerminal() {
        return this == APPROVED || this == REJECTED;
    }
}
