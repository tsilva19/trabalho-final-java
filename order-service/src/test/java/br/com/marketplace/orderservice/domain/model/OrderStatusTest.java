package br.com.marketplace.orderservice.domain.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class OrderStatusTest {

    // ── canTransitionTo: valid edges ──────────────────────────────────────────

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource({
        "PENDING,          CONFIRMED",
        "PENDING,          CANCELLED",
        "CONFIRMED,        PAYMENT_PENDING",
        "CONFIRMED,        CANCELLED",
        "PAYMENT_PENDING,  PAID",
        "PAYMENT_PENDING,  CONFIRMED",   // rejection < 3 attempts
        "PAYMENT_PENDING,  CANCELLED",   // rejection = 3 attempts
    })
    void should_allow_valid_transitions(OrderStatus from, OrderStatus to) {
        assertThat(from.canTransitionTo(to)).isTrue();
    }

    // ── canTransitionTo: invalid edges ────────────────────────────────────────

    @ParameterizedTest(name = "{0} → {1} must be rejected")
    @CsvSource({
        "PENDING,          PAYMENT_PENDING",
        "PENDING,          PAID",
        "CONFIRMED,        PENDING",
        "CONFIRMED,        PAID",
        "PAYMENT_PENDING,  PENDING",
        "PAID,             CONFIRMED",
        "PAID,             CANCELLED",
        "PAID,             PENDING",
        "CANCELLED,        PENDING",
        "CANCELLED,        CONFIRMED",
        "CANCELLED,        PAID",
    })
    void should_reject_invalid_transitions(OrderStatus from, OrderStatus to) {
        assertThat(from.canTransitionTo(to)).isFalse();
    }

    // ── Terminal and active helpers ───────────────────────────────────────────

    @Test
    void should_identify_terminal_states() {
        assertThat(OrderStatus.PAID.isTerminal()).isTrue();
        assertThat(OrderStatus.CANCELLED.isTerminal()).isTrue();
        assertThat(OrderStatus.PENDING.isTerminal()).isFalse();
        assertThat(OrderStatus.CONFIRMED.isTerminal()).isFalse();
        assertThat(OrderStatus.PAYMENT_PENDING.isTerminal()).isFalse();
    }

    @Test
    void should_identify_active_states() {
        assertThat(OrderStatus.PENDING.isActive()).isTrue();
        assertThat(OrderStatus.CONFIRMED.isActive()).isTrue();
        assertThat(OrderStatus.PAYMENT_PENDING.isActive()).isTrue();
        assertThat(OrderStatus.PAID.isActive()).isFalse();
        assertThat(OrderStatus.CANCELLED.isActive()).isFalse();
    }

    @Test
    void should_have_no_outgoing_transitions_from_terminal_states() {
        assertThat(OrderStatus.PAID.allowedTransitions()).isEmpty();
        assertThat(OrderStatus.CANCELLED.allowedTransitions()).isEmpty();
    }
}
