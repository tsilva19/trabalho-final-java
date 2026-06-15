package br.com.marketplace.orderservice.domain.exception;

import br.com.marketplace.orderservice.domain.model.vo.CustomerId;
import br.com.marketplace.orderservice.domain.model.vo.OrderId;
import br.com.marketplace.orderservice.domain.model.vo.PaymentId;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that every domain exception carries its contextual id accessors
 * and produces a human-readable message — properties the GlobalExceptionHandler
 * relies on when building RFC 7807 responses.
 */
class DomainExceptionTest {

    private final OrderId   orderId   = OrderId.generate();
    private final CustomerId customerId = CustomerId.of(UUID.randomUUID());
    private final PaymentId paymentId = PaymentId.generate();

    // ── Existing exceptions ───────────────────────────────────────────────────

    @Test
    void orderNotFoundException_should_carry_orderId() {
        var ex = new OrderNotFoundException(orderId);
        assertThat(ex.orderId()).isEqualTo(orderId);
        assertThat(ex.getMessage()).contains(orderId.toString());
    }

    @Test
    void invalidOrderStateException_should_carry_orderId_and_reason() {
        var ex = new InvalidOrderStateException(orderId, "some reason");
        assertThat(ex.orderId()).isEqualTo(orderId);
        assertThat(ex.getMessage()).contains(orderId.toString()).contains("some reason");
    }

    @Test
    void customerBlockedException_should_carry_customerId() {
        var ex = new CustomerBlockedException(customerId);
        assertThat(ex.customerId()).isEqualTo(customerId);
        assertThat(ex.getMessage()).contains(customerId.toString());
    }

    @Test
    void duplicateActiveOrderException_should_carry_customerId() {
        var ex = new DuplicateActiveOrderException(customerId);
        assertThat(ex.customerId()).isEqualTo(customerId);
        assertThat(ex.getMessage()).contains(customerId.toString());
    }

    // ── New exceptions ────────────────────────────────────────────────────────

    @Test
    void customerNotFoundException_should_carry_customerId() {
        var ex = new CustomerNotFoundException(customerId);
        assertThat(ex.customerId()).isEqualTo(customerId);
        assertThat(ex.getMessage()).contains(customerId.toString());
    }

    @Test
    void paymentNotFoundException_should_carry_paymentId() {
        var ex = new PaymentNotFoundException(paymentId);
        assertThat(ex.paymentId()).isEqualTo(paymentId);
        assertThat(ex.getMessage()).contains(paymentId.toString());
    }

    @Test
    void productNotFoundException_should_carry_productId() {
        var ex = new ProductNotFoundException("PROD-42");
        assertThat(ex.productId()).isEqualTo("PROD-42");
        assertThat(ex.getMessage()).contains("PROD-42");
    }

    @Test
    void productUnavailableException_should_carry_productId() {
        var ex = new ProductUnavailableException("PROD-42");
        assertThat(ex.productId()).isEqualTo("PROD-42");
        assertThat(ex.getMessage()).contains("PROD-42");
    }

    @Test
    void paymentGatewayException_should_support_message_only_constructor() {
        var ex = new PaymentGatewayException("circuit open");
        assertThat(ex.getMessage()).isEqualTo("circuit open");
        assertThat(ex.getCause()).isNull();
    }

    @Test
    void paymentGatewayException_should_support_cause_wrapping() {
        var root = new RuntimeException("connect timeout");
        var ex   = new PaymentGatewayException("gateway unreachable", root);
        assertThat(ex.getCause()).isSameAs(root);
    }

    @Test
    void orderConcurrentModificationException_should_carry_orderId() {
        var ex = new OrderConcurrentModificationException(orderId);
        assertThat(ex.orderId()).isEqualTo(orderId);
        assertThat(ex.getMessage()).contains(orderId.toString());
    }

    @Test
    void orderConcurrentModificationException_should_support_cause_wrapping() {
        var root = new RuntimeException("version mismatch");
        var ex   = new OrderConcurrentModificationException(orderId, root);
        assertThat(ex.getCause()).isSameAs(root);
        assertThat(ex.orderId()).isEqualTo(orderId);
    }

    // ── Runtime hierarchy ─────────────────────────────────────────────────────

    @Test
    void all_domain_exceptions_should_extend_RuntimeException() {
        assertThat(new OrderNotFoundException(orderId))
                .isInstanceOf(RuntimeException.class);
        assertThat(new InvalidOrderStateException(orderId, "r"))
                .isInstanceOf(RuntimeException.class);
        assertThat(new CustomerBlockedException(customerId))
                .isInstanceOf(RuntimeException.class);
        assertThat(new DuplicateActiveOrderException(customerId))
                .isInstanceOf(RuntimeException.class);
        assertThat(new CustomerNotFoundException(customerId))
                .isInstanceOf(RuntimeException.class);
        assertThat(new PaymentNotFoundException(paymentId))
                .isInstanceOf(RuntimeException.class);
        assertThat(new ProductNotFoundException("P1"))
                .isInstanceOf(RuntimeException.class);
        assertThat(new ProductUnavailableException("P1"))
                .isInstanceOf(RuntimeException.class);
        assertThat(new PaymentGatewayException("err"))
                .isInstanceOf(RuntimeException.class);
        assertThat(new OrderConcurrentModificationException(orderId))
                .isInstanceOf(RuntimeException.class);
    }
}
