package br.com.marketplace.orderservice.domain.model;

import br.com.marketplace.orderservice.domain.model.vo.Money;
import br.com.marketplace.orderservice.domain.model.vo.OrderId;
import br.com.marketplace.orderservice.domain.model.vo.PaymentId;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static br.com.marketplace.orderservice.domain.model.OrderTestFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentTest {

    private static final OrderId ORDER_ID = OrderId.generate();

    // ── Creation ──────────────────────────────────────────────────────────────

    @Nested
    class WhenCreated {

        private final Payment payment = pendingPayment(ORDER_ID);

        @Test
        void should_start_with_status_pending() {
            assertThat(payment.status()).isEqualTo(PaymentStatus.PENDING);
        }

        @Test
        void should_have_null_gateway_payment_id() {
            assertThat(payment.gatewayPaymentId()).isNull();
        }

        @Test
        void should_have_non_null_id() {
            assertThat(payment.id()).isNotNull();
            assertThat(payment.id().value()).isNotNull();
        }

        @Test
        void should_carry_the_provided_order_id() {
            assertThat(payment.orderId()).isEqualTo(ORDER_ID);
        }

        @Test
        void should_carry_the_provided_amount() {
            assertThat(payment.amount()).isEqualTo(AMOUNT_20);
        }

        @Test
        void should_have_version_zero() {
            assertThat(payment.version()).isZero();
        }

        @Test
        void should_have_timestamps_not_null() {
            assertThat(payment.createdAt()).isNotNull();
            assertThat(payment.updatedAt()).isNotNull();
        }
    }

    // ── Reconstitute ──────────────────────────────────────────────────────────

    @Nested
    class Reconstitute {

        @Test
        void should_restore_all_fields() {
            PaymentId pid = PaymentId.generate();
            Instant created = Instant.parse("2024-03-01T00:00:00Z");
            Instant updated = Instant.parse("2024-03-02T00:00:00Z");

            Payment p = Payment.reconstitute(pid, ORDER_ID, AMOUNT_20,
                    PaymentStatus.APPROVED, "GW-123", created, updated, 2);

            assertThat(p.id()).isEqualTo(pid);
            assertThat(p.orderId()).isEqualTo(ORDER_ID);
            assertThat(p.amount()).isEqualTo(AMOUNT_20);
            assertThat(p.status()).isEqualTo(PaymentStatus.APPROVED);
            assertThat(p.gatewayPaymentId()).isEqualTo("GW-123");
            assertThat(p.createdAt()).isEqualTo(created);
            assertThat(p.updatedAt()).isEqualTo(updated);
            assertThat(p.version()).isEqualTo(2);
        }
    }

    // ── Approve ───────────────────────────────────────────────────────────────

    @Nested
    class Approve {

        @Test
        void should_transition_pending_to_approved() {
            Payment p = pendingPayment(ORDER_ID);
            p.approve("GW-001");
            assertThat(p.status()).isEqualTo(PaymentStatus.APPROVED);
        }

        @Test
        void should_set_gateway_payment_id_on_approval() {
            Payment p = pendingPayment(ORDER_ID);
            p.approve("GW-APPROVAL-XYZ");
            assertThat(p.gatewayPaymentId()).isEqualTo("GW-APPROVAL-XYZ");
        }

        @Test
        void should_update_timestamp_on_approval() {
            Payment p = pendingPayment(ORDER_ID);
            Instant before = p.updatedAt();
            p.approve("GW-001");
            // updatedAt must be equal to or after the initial value
            assertThat(p.updatedAt()).isAfterOrEqualTo(before);
        }

        @Test
        void should_throw_when_already_approved() {
            Payment p = approvedPayment(ORDER_ID);
            assertThatThrownBy(() -> p.approve("GW-DUPLICATE"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("APPROVED");
        }

        @Test
        void should_throw_when_already_rejected() {
            Payment p = rejectedPayment(ORDER_ID);
            assertThatThrownBy(() -> p.approve("GW-LATE"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("REJECTED");
        }

        @Test
        void should_throw_when_gateway_payment_id_is_null() {
            Payment p = pendingPayment(ORDER_ID);
            assertThatThrownBy(() -> p.approve(null))
                    .isInstanceOf(NullPointerException.class);
        }
    }

    // ── Reject ────────────────────────────────────────────────────────────────

    @Nested
    class Reject {

        @Test
        void should_transition_pending_to_rejected() {
            Payment p = pendingPayment(ORDER_ID);
            p.reject("GW-REJ-001");
            assertThat(p.status()).isEqualTo(PaymentStatus.REJECTED);
        }

        @Test
        void should_set_gateway_payment_id_on_rejection() {
            Payment p = pendingPayment(ORDER_ID);
            p.reject("GW-REJ-XYZ");
            assertThat(p.gatewayPaymentId()).isEqualTo("GW-REJ-XYZ");
        }

        @Test
        void should_throw_when_already_rejected() {
            Payment p = rejectedPayment(ORDER_ID);
            assertThatThrownBy(() -> p.reject("GW-DUPLICATE"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("REJECTED");
        }

        @Test
        void should_throw_when_already_approved() {
            Payment p = approvedPayment(ORDER_ID);
            assertThatThrownBy(() -> p.reject("GW-LATE"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("APPROVED");
        }

        @Test
        void should_throw_when_gateway_payment_id_is_null() {
            Payment p = pendingPayment(ORDER_ID);
            assertThatThrownBy(() -> p.reject(null))
                    .isInstanceOf(NullPointerException.class);
        }
    }

    // ── Terminal states are immutable ─────────────────────────────────────────

    @Nested
    class TerminalStates {

        @Test
        void should_not_allow_any_transition_from_approved() {
            Payment p = approvedPayment(ORDER_ID);
            assertThat(PaymentStatus.APPROVED.isTerminal()).isTrue();
            assertThatThrownBy(() -> p.approve("GW-X"))
                    .isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> p.reject("GW-X"))
                    .isInstanceOf(IllegalStateException.class);
        }

        @Test
        void should_not_allow_any_transition_from_rejected() {
            Payment p = rejectedPayment(ORDER_ID);
            assertThat(PaymentStatus.REJECTED.isTerminal()).isTrue();
            assertThatThrownBy(() -> p.reject("GW-X"))
                    .isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> p.approve("GW-X"))
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    // ── Null guards ───────────────────────────────────────────────────────────

    @Nested
    class NullGuards {

        @Test
        void should_throw_when_order_id_is_null() {
            assertThatThrownBy(() -> Payment.create(null, AMOUNT_20))
                    .isInstanceOf(NullPointerException.class);
        }

        @Test
        void should_throw_when_amount_is_null() {
            assertThatThrownBy(() -> Payment.create(ORDER_ID, null))
                    .isInstanceOf(NullPointerException.class);
        }
    }

    // ── Amount integrity ──────────────────────────────────────────────────────

    @Nested
    class AmountIntegrity {

        @Test
        void should_preserve_amount_after_approval() {
            Money amount = Money.ofBRL("199.90");
            Payment p = Payment.create(ORDER_ID, amount);
            p.approve("GW-OK");
            assertThat(p.amount()).isEqualTo(amount);
        }

        @Test
        void should_preserve_amount_after_rejection() {
            Money amount = Money.ofBRL("49.90");
            Payment p = Payment.create(ORDER_ID, amount);
            p.reject("GW-REJ");
            assertThat(p.amount()).isEqualTo(amount);
        }
    }
}
