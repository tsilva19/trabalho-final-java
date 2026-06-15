package br.com.marketplace.orderservice.domain.model;

import br.com.marketplace.orderservice.domain.exception.InvalidOrderStateException;
import br.com.marketplace.orderservice.domain.model.vo.CustomerId;
import br.com.marketplace.orderservice.domain.model.vo.Money;
import br.com.marketplace.orderservice.domain.model.vo.OrderId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static br.com.marketplace.orderservice.domain.model.OrderTestFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderTest {

    // ── Creation ──────────────────────────────────────────────────────────────

    @Nested
    class WhenCreated {

        private Order order;

        @BeforeEach
        void setUp() {
            order = pendingOrder();
        }

        @Test
        void should_start_with_status_pending() {
            assertThat(order.status()).isEqualTo(OrderStatus.PENDING);
        }

        @Test
        void should_have_no_items() {
            assertThat(order.items()).isEmpty();
        }

        @Test
        void should_have_zero_payment_attempts() {
            assertThat(order.paymentAttempts()).isZero();
        }

        @Test
        void should_have_version_zero() {
            assertThat(order.version()).isZero();
        }

        @Test
        void should_have_non_null_id() {
            assertThat(order.id()).isNotNull();
            assertThat(order.id().value()).isNotNull();
        }

        @Test
        void should_have_non_null_customer_id() {
            assertThat(order.customerId()).isEqualTo(CUSTOMER_A);
        }

        @Test
        void should_have_timestamps_not_null() {
            assertThat(order.createdAt()).isNotNull();
            assertThat(order.updatedAt()).isNotNull();
        }

        @Test
        void should_report_not_reached_max_payment_attempts() {
            assertThat(order.hasReachedMaxPaymentAttempts()).isFalse();
        }

        @Test
        void should_have_zero_total_amount_when_empty() {
            assertThat(order.totalAmount()).isEqualTo(Money.ZERO_BRL);
        }
    }

    // ── Reconstitute ──────────────────────────────────────────────────────────

    @Nested
    class Reconstitute {

        @Test
        void should_restore_all_fields() {
            OrderId id = OrderId.generate();
            CustomerId cid = CustomerId.of(UUID.randomUUID());
            Instant created = Instant.parse("2024-01-01T00:00:00Z");
            Instant updated = Instant.parse("2024-01-02T00:00:00Z");
            OrderItem item = OrderItem.reconstitute(id, PRODUCT_A, "Product A", 3, PRICE_10);

            Order o = Order.reconstitute(id, cid, List.of(item),
                    OrderStatus.CONFIRMED, 1, created, updated, 5);

            assertThat(o.id()).isEqualTo(id);
            assertThat(o.customerId()).isEqualTo(cid);
            assertThat(o.status()).isEqualTo(OrderStatus.CONFIRMED);
            assertThat(o.paymentAttempts()).isEqualTo(1);
            assertThat(o.createdAt()).isEqualTo(created);
            assertThat(o.updatedAt()).isEqualTo(updated);
            assertThat(o.version()).isEqualTo(5);
            assertThat(o.items()).hasSize(1);
        }
    }

    // ── Add item ──────────────────────────────────────────────────────────────

    @Nested
    class AddItem {

        private Order order;

        @BeforeEach
        void setUp() {
            order = pendingOrder();
        }

        @Test
        void should_add_new_item() {
            order.addItem(PRODUCT_A, "Widget", 2);
            assertThat(order.items()).hasSize(1);
            assertThat(order.items().get(0).quantity()).isEqualTo(2);
        }

        @Test
        void should_increment_quantity_when_product_already_present() {
            order.addItem(PRODUCT_A, "Widget", 2);
            order.addItem(PRODUCT_A, "Widget", 3);
            assertThat(order.items()).hasSize(1);
            assertThat(order.items().get(0).quantity()).isEqualTo(5);
        }

        @Test
        void should_add_distinct_products_as_separate_items() {
            order.addItem(PRODUCT_A, "Widget", 1);
            order.addItem(PRODUCT_B, "Gadget", 1);
            assertThat(order.items()).hasSize(2);
        }

        @Test
        void should_throw_when_order_is_not_pending() {
            Order confirmed = confirmedOrder();
            assertThatThrownBy(() -> confirmed.addItem(PRODUCT_B, "Gadget", 1))
                    .isInstanceOf(InvalidOrderStateException.class);
        }

        @Test
        void should_return_unmodifiable_items_list() {
            order.addItem(PRODUCT_A, "Widget", 1);
            List<OrderItem> items = order.items();
            assertThatThrownBy(() -> items.add(OrderItem.reconstitute(order.id(), PRODUCT_B, "X", 1, PRICE_5)))
                    .isInstanceOf(UnsupportedOperationException.class);
        }
    }

    // ── Apply item price ──────────────────────────────────────────────────────

    @Nested
    class ApplyItemPrice {

        @Test
        void should_set_price_on_matching_item() {
            Order o = pendingOrderWithItem();
            o.applyItemPrice(PRODUCT_A, PRICE_10);
            assertThat(o.items().get(0).unitPrice()).isEqualTo(PRICE_10);
        }

        @Test
        void should_throw_when_product_id_not_found() {
            Order o = pendingOrderWithItem();
            assertThatThrownBy(() -> o.applyItemPrice("UNKNOWN-PRODUCT", PRICE_10))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("UNKNOWN-PRODUCT");
        }
    }

    // ── Confirm ───────────────────────────────────────────────────────────────

    @Nested
    class Confirm {

        @Test
        void should_transition_to_confirmed_when_has_items() {
            Order o = pendingOrderWithItem();
            o.applyItemPrice(PRODUCT_A, PRICE_10);
            o.confirm();
            assertThat(o.status()).isEqualTo(OrderStatus.CONFIRMED);
        }

        @Test
        void should_throw_when_no_items() {
            Order o = pendingOrder();
            assertThatThrownBy(o::confirm)
                    .isInstanceOf(InvalidOrderStateException.class)
                    .hasMessageContaining("no items");
        }

        @Test
        void should_throw_when_already_confirmed() {
            Order o = confirmedOrder();
            assertThatThrownBy(o::confirm)
                    .isInstanceOf(InvalidOrderStateException.class);
        }

        @Test
        void should_throw_when_cancelled() {
            Order o = cancelledOrder();
            assertThatThrownBy(o::confirm)
                    .isInstanceOf(InvalidOrderStateException.class);
        }
    }

    // ── Payment flow ──────────────────────────────────────────────────────────

    @Nested
    class StartPayment {

        @Test
        void should_transition_confirmed_to_payment_pending() {
            Order o = confirmedOrder();
            o.startPayment();
            assertThat(o.status()).isEqualTo(OrderStatus.PAYMENT_PENDING);
        }

        @Test
        void should_throw_when_pending() {
            Order o = pendingOrder();
            assertThatThrownBy(o::startPayment)
                    .isInstanceOf(InvalidOrderStateException.class);
        }

        @Test
        void should_throw_when_already_payment_pending() {
            Order o = paymentPendingOrder();
            assertThatThrownBy(o::startPayment)
                    .isInstanceOf(InvalidOrderStateException.class);
        }
    }

    @Nested
    class MarkPaid {

        @Test
        void should_transition_payment_pending_to_paid() {
            Order o = paymentPendingOrder();
            o.markPaid();
            assertThat(o.status()).isEqualTo(OrderStatus.PAID);
        }

        @Test
        void should_throw_when_confirmed() {
            Order o = confirmedOrder();
            assertThatThrownBy(o::markPaid)
                    .isInstanceOf(InvalidOrderStateException.class);
        }

        @Test
        void should_throw_when_pending() {
            Order o = pendingOrder();
            assertThatThrownBy(o::markPaid)
                    .isInstanceOf(InvalidOrderStateException.class);
        }
    }

    @Nested
    class RejectPayment {

        @Test
        void should_return_to_confirmed_when_first_rejection() {
            Order o = confirmedOrder();
            o.startPayment();
            o.rejectPayment();
            assertThat(o.status()).isEqualTo(OrderStatus.CONFIRMED);
            assertThat(o.paymentAttempts()).isEqualTo(1);
        }

        @Test
        void should_return_to_confirmed_when_second_rejection() {
            Order o = confirmedOrderAfterOneRejection();
            o.startPayment();
            o.rejectPayment();
            assertThat(o.status()).isEqualTo(OrderStatus.CONFIRMED);
            assertThat(o.paymentAttempts()).isEqualTo(2);
        }

        @Test
        void should_cancel_when_third_rejection_reaches_max_attempts() {
            Order o = confirmedOrderAfterTwoRejections();
            o.startPayment();
            o.rejectPayment();
            assertThat(o.status()).isEqualTo(OrderStatus.CANCELLED);
            assertThat(o.paymentAttempts()).isEqualTo(Order.MAX_PAYMENT_ATTEMPTS);
        }

        @Test
        void should_report_max_attempts_reached_after_three_rejections() {
            Order o = cancelledOrderAfterMaxRejections();
            assertThat(o.hasReachedMaxPaymentAttempts()).isTrue();
        }

        @Test
        void should_throw_when_not_in_payment_pending() {
            Order o = confirmedOrder();
            assertThatThrownBy(o::rejectPayment)
                    .isInstanceOf(InvalidOrderStateException.class);
        }
    }

    // ── Cancel ────────────────────────────────────────────────────────────────

    @Nested
    class Cancel {

        @Test
        void should_cancel_pending_order() {
            Order o = pendingOrder();
            o.cancel();
            assertThat(o.status()).isEqualTo(OrderStatus.CANCELLED);
        }

        @Test
        void should_cancel_confirmed_order() {
            Order o = confirmedOrder();
            o.cancel();
            assertThat(o.status()).isEqualTo(OrderStatus.CANCELLED);
        }

        @Test
        void should_throw_when_order_is_paid() {
            Order o = paidOrder();
            assertThatThrownBy(o::cancel)
                    .isInstanceOf(InvalidOrderStateException.class)
                    .hasMessageContaining("paid orders cannot be cancelled");
        }

        @Test
        void should_throw_when_order_is_already_cancelled() {
            Order o = cancelledOrder();
            assertThatThrownBy(o::cancel)
                    .isInstanceOf(InvalidOrderStateException.class)
                    .hasMessageContaining("already cancelled");
        }

        @Test
        void should_throw_when_payment_is_pending() {
            Order o = paymentPendingOrder();
            assertThatThrownBy(o::cancel)
                    .isInstanceOf(InvalidOrderStateException.class)
                    .hasMessageContaining("pending payment");
        }
    }

    // ── Total amount ──────────────────────────────────────────────────────────

    @Nested
    class TotalAmount {

        @Test
        void should_be_zero_for_empty_order() {
            Order o = pendingOrder();
            assertThat(o.totalAmount()).isEqualTo(Money.ZERO_BRL);
        }

        @Test
        void should_ignore_items_without_price() {
            Order o = pendingOrderWithItem();
            assertThat(o.totalAmount()).isEqualTo(Money.ZERO_BRL);
        }

        @Test
        void should_compute_total_from_priced_items() {
            Order o = pendingOrderWithTwoItems();
            o.applyItemPrice(PRODUCT_A, PRICE_10);  // 2 × 10 = 20
            o.applyItemPrice(PRODUCT_B, PRICE_5);   // 3 × 5  = 15
            assertThat(o.totalAmount()).isEqualTo(Money.ofBRL("35.00"));
        }

        @Test
        void should_compute_total_correctly_after_quantity_increment() {
            Order o = pendingOrder();
            o.addItem(PRODUCT_A, "Widget", 2);
            o.addItem(PRODUCT_A, "Widget", 3); // qty now 5
            o.applyItemPrice(PRODUCT_A, PRICE_10);
            assertThat(o.totalAmount()).isEqualTo(Money.ofBRL("50.00"));
        }
    }

    // ── HasReachedMaxPaymentAttempts ──────────────────────────────────────────

    @Nested
    class HasReachedMaxPaymentAttempts {

        @Test
        void should_be_false_for_new_order() {
            assertThat(pendingOrder().hasReachedMaxPaymentAttempts()).isFalse();
        }

        @Test
        void should_be_false_after_one_rejection() {
            assertThat(confirmedOrderAfterOneRejection().hasReachedMaxPaymentAttempts()).isFalse();
        }

        @Test
        void should_be_false_after_two_rejections() {
            assertThat(confirmedOrderAfterTwoRejections().hasReachedMaxPaymentAttempts()).isFalse();
        }

        @Test
        void should_be_true_after_three_rejections() {
            assertThat(cancelledOrderAfterMaxRejections().hasReachedMaxPaymentAttempts()).isTrue();
        }
    }

    // ── Null guard ────────────────────────────────────────────────────────────

    @Nested
    class NullGuards {

        @Test
        void should_throw_when_customer_id_is_null() {
            assertThatThrownBy(() -> Order.create(null))
                    .isInstanceOf(NullPointerException.class);
        }

        @Test
        void should_throw_when_item_price_is_null() {
            Order o = pendingOrderWithItem();
            assertThatThrownBy(() -> o.applyItemPrice(PRODUCT_A, null))
                    .isInstanceOf(NullPointerException.class);
        }
    }
}
