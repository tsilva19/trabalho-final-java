package br.com.marketplace.orderservice.domain.model;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentStatusTest {

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource({
        "PENDING, APPROVED",
        "PENDING, REJECTED",
    })
    void should_allow_valid_transitions(PaymentStatus from, PaymentStatus to) {
        assertThat(from.canTransitionTo(to)).isTrue();
    }

    @ParameterizedTest(name = "{0} → {1} must be rejected")
    @CsvSource({
        "APPROVED, PENDING",
        "APPROVED, REJECTED",
        "REJECTED, PENDING",
        "REJECTED, APPROVED",
    })
    void should_reject_invalid_transitions(PaymentStatus from, PaymentStatus to) {
        assertThat(from.canTransitionTo(to)).isFalse();
    }

    @Test
    void should_identify_terminal_states() {
        assertThat(PaymentStatus.APPROVED.isTerminal()).isTrue();
        assertThat(PaymentStatus.REJECTED.isTerminal()).isTrue();
        assertThat(PaymentStatus.PENDING.isTerminal()).isFalse();
    }

    @Test
    void should_have_no_outgoing_transitions_from_terminal_states() {
        assertThat(PaymentStatus.APPROVED.allowedTransitions()).isEmpty();
        assertThat(PaymentStatus.REJECTED.allowedTransitions()).isEmpty();
    }
}
