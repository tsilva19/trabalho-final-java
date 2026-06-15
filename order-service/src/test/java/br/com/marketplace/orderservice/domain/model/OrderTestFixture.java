package br.com.marketplace.orderservice.domain.model;

import br.com.marketplace.orderservice.domain.model.vo.CustomerId;
import br.com.marketplace.orderservice.domain.model.vo.Money;
import br.com.marketplace.orderservice.domain.model.vo.OrderId;

/**
 * Factory for test Order / Payment instances in specific lifecycle states.
 *
 * All methods return fresh instances so tests remain independent.
 * Placed in the same package as Order so it can be imported by test classes
 * in neighbouring packages without a wildcard import.
 */
public final class OrderTestFixture {

    private OrderTestFixture() {}

    // ── Constants ─────────────────────────────────────────────────────────────

    public static final CustomerId CUSTOMER_A =
            CustomerId.of("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    public static final CustomerId CUSTOMER_B =
            CustomerId.of("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");

    public static final String PRODUCT_A  = "PROD-A";
    public static final String PRODUCT_B  = "PROD-B";

    public static final Money PRICE_10  = Money.ofBRL("10.00");
    public static final Money PRICE_5   = Money.ofBRL("5.00");
    public static final Money AMOUNT_20 = Money.ofBRL("20.00");

    // ── Order factories ───────────────────────────────────────────────────────

    /** PENDING, no items. */
    public static Order pendingOrder() {
        return Order.create(CUSTOMER_A);
    }

    /** PENDING with 1 item (qty=2, no price). */
    public static Order pendingOrderWithItem() {
        Order o = pendingOrder();
        o.addItem(PRODUCT_A, "Product A", 2);
        return o;
    }

    /** PENDING with 2 distinct items (no prices). */
    public static Order pendingOrderWithTwoItems() {
        Order o = pendingOrder();
        o.addItem(PRODUCT_A, "Product A", 2);
        o.addItem(PRODUCT_B, "Product B", 3);
        return o;
    }

    /** CONFIRMED — 1 item PROD-A qty=2 at BRL 10.00 → total BRL 20.00. */
    public static Order confirmedOrder() {
        Order o = pendingOrderWithItem();
        o.applyItemPrice(PRODUCT_A, PRICE_10);
        o.confirm();
        return o;
    }

    /** PAYMENT_PENDING. */
    public static Order paymentPendingOrder() {
        Order o = confirmedOrder();
        o.startPayment();
        return o;
    }

    /** PAID. */
    public static Order paidOrder() {
        Order o = paymentPendingOrder();
        o.markPaid();
        return o;
    }

    /** CANCELLED (cancelled directly from PENDING). */
    public static Order cancelledOrder() {
        Order o = pendingOrder();
        o.cancel();
        return o;
    }

    /** CONFIRMED after 1 payment rejection (paymentAttempts=1). */
    public static Order confirmedOrderAfterOneRejection() {
        Order o = confirmedOrder();
        o.startPayment();
        o.rejectPayment();
        return o;
    }

    /** CONFIRMED after 2 payment rejections (paymentAttempts=2). */
    public static Order confirmedOrderAfterTwoRejections() {
        Order o = confirmedOrder();
        o.startPayment();
        o.rejectPayment();
        o.startPayment();
        o.rejectPayment();
        return o;
    }

    /** CANCELLED after exactly MAX_PAYMENT_ATTEMPTS rejections. */
    public static Order cancelledOrderAfterMaxRejections() {
        Order o = confirmedOrder();
        for (int i = 0; i < Order.MAX_PAYMENT_ATTEMPTS; i++) {
            o.startPayment();
            o.rejectPayment();
        }
        return o;
    }

    // ── Payment factories ─────────────────────────────────────────────────────

    /** PENDING Payment tied to the given order. */
    public static Payment pendingPayment(OrderId orderId) {
        return Payment.create(orderId, AMOUNT_20);
    }

    /** APPROVED Payment. */
    public static Payment approvedPayment(OrderId orderId) {
        Payment p = pendingPayment(orderId);
        p.approve("GW-APPROVED-001");
        return p;
    }

    /** REJECTED Payment. */
    public static Payment rejectedPayment(OrderId orderId) {
        Payment p = pendingPayment(orderId);
        p.reject("GW-REJECTED-001");
        return p;
    }
}
