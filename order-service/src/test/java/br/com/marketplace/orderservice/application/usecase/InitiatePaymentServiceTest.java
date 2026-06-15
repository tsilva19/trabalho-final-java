package br.com.marketplace.orderservice.application.usecase;

import br.com.marketplace.orderservice.domain.exception.OrderNotFoundException;
import br.com.marketplace.orderservice.domain.exception.PaymentGatewayException;
import br.com.marketplace.orderservice.domain.exception.PaymentNotFoundException;
import br.com.marketplace.orderservice.domain.model.Order;
import br.com.marketplace.orderservice.domain.model.OrderStatus;
import br.com.marketplace.orderservice.domain.model.Payment;
import br.com.marketplace.orderservice.domain.model.PaymentStatus;
import br.com.marketplace.orderservice.domain.model.vo.OrderId;
import br.com.marketplace.orderservice.domain.model.vo.PaymentId;
import br.com.marketplace.orderservice.domain.port.in.InitiatePaymentUseCase;
import br.com.marketplace.orderservice.domain.port.out.NotificationServicePort;
import br.com.marketplace.orderservice.domain.port.out.OrderRepository;
import br.com.marketplace.orderservice.domain.port.out.PaymentGatewayPort;
import br.com.marketplace.orderservice.domain.port.out.PaymentRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Optional;

import static br.com.marketplace.orderservice.domain.model.OrderTestFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class InitiatePaymentServiceTest {

    @Mock OrderRepository orderRepository;
    @Mock PaymentRepository paymentRepository;
    @Mock PaymentGatewayPort paymentGatewayPort;
    @Mock NotificationServicePort notificationServicePort;
    @Mock IdempotencyService idempotencyService;

    private OrderMetrics metrics;
    private InitiatePaymentService service;

    private static final String IDEM_KEY = "key-pay-001";
    private static final String GW_APPROVED_ID = "GW-APPROVED-001";
    private static final String GW_REJECTED_ID = "GW-REJECTED-001";

    @BeforeEach
    void setUp() {
        metrics = spy(new OrderMetrics(new SimpleMeterRegistry()));
        service = new InitiatePaymentService(
                orderRepository, paymentRepository, paymentGatewayPort,
                notificationServicePort, idempotencyService, metrics);

        when(idempotencyService.findResult(IDEM_KEY)).thenReturn(Optional.empty());
        when(paymentRepository.save(any(Payment.class))).thenAnswer(inv -> inv.getArgument(0));
        when(orderRepository.save(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    // ── Gateway APPROVED ──────────────────────────────────────────────────────

    @Nested
    class GatewayApproved {

        private Order confirmedOrder;

        @BeforeEach
        void loadConfirmedOrder() {
            confirmedOrder = confirmedOrder();
            when(orderRepository.findById(confirmedOrder.id())).thenReturn(Optional.of(confirmedOrder));
            when(paymentGatewayPort.requestPayment(any(), any()))
                    .thenReturn(new PaymentGatewayPort.Response(GW_APPROVED_ID, PaymentStatus.APPROVED));
        }

        @Test
        void should_return_approved_payment() {
            Payment result = service.initiatePayment(
                    new InitiatePaymentUseCase.Command(confirmedOrder.id(), IDEM_KEY));
            assertThat(result.status()).isEqualTo(PaymentStatus.APPROVED);
        }

        @Test
        void should_set_gateway_payment_id_on_approved_payment() {
            Payment result = service.initiatePayment(
                    new InitiatePaymentUseCase.Command(confirmedOrder.id(), IDEM_KEY));
            assertThat(result.gatewayPaymentId()).isEqualTo(GW_APPROVED_ID);
        }

        @Test
        void should_mark_order_as_paid() {
            service.initiatePayment(
                    new InitiatePaymentUseCase.Command(confirmedOrder.id(), IDEM_KEY));
            assertThat(confirmedOrder.status()).isEqualTo(OrderStatus.PAID);
        }

        @Test
        void should_send_paid_notification() {
            service.initiatePayment(
                    new InitiatePaymentUseCase.Command(confirmedOrder.id(), IDEM_KEY));
            verify(notificationServicePort).notifyOrderPaid(
                    confirmedOrder.customerId(), confirmedOrder.id());
        }

        @Test
        void should_record_payment_initiated_and_approved_metrics() {
            service.initiatePayment(
                    new InitiatePaymentUseCase.Command(confirmedOrder.id(), IDEM_KEY));
            verify(metrics).recordPaymentInitiated();
            verify(metrics).recordPaymentApproved("gateway");
        }

        @Test
        void should_persist_payment_and_order() {
            service.initiatePayment(
                    new InitiatePaymentUseCase.Command(confirmedOrder.id(), IDEM_KEY));
            verify(paymentRepository).save(any(Payment.class));
            verify(orderRepository).save(confirmedOrder);
        }

        @Test
        void should_save_idempotency_key() {
            service.initiatePayment(
                    new InitiatePaymentUseCase.Command(confirmedOrder.id(), IDEM_KEY));
            verify(idempotencyService).saveResult(eq(IDEM_KEY), anyString());
        }
    }

    // ── Gateway REJECTED (first attempt) ─────────────────────────────────────

    @Nested
    class GatewayRejectedFirstAttempt {

        private Order confirmedOrder;

        @BeforeEach
        void loadConfirmedOrder() {
            confirmedOrder = confirmedOrder(); // paymentAttempts=0
            when(orderRepository.findById(confirmedOrder.id())).thenReturn(Optional.of(confirmedOrder));
            when(paymentGatewayPort.requestPayment(any(), any()))
                    .thenReturn(new PaymentGatewayPort.Response(GW_REJECTED_ID, PaymentStatus.REJECTED));
        }

        @Test
        void should_return_rejected_payment() {
            Payment result = service.initiatePayment(
                    new InitiatePaymentUseCase.Command(confirmedOrder.id(), IDEM_KEY));
            assertThat(result.status()).isEqualTo(PaymentStatus.REJECTED);
        }

        @Test
        void should_return_order_to_confirmed_after_first_rejection() {
            service.initiatePayment(
                    new InitiatePaymentUseCase.Command(confirmedOrder.id(), IDEM_KEY));
            assertThat(confirmedOrder.status()).isEqualTo(OrderStatus.CONFIRMED);
            assertThat(confirmedOrder.paymentAttempts()).isEqualTo(1);
        }

        @Test
        void should_not_send_notification_when_below_max_attempts() {
            service.initiatePayment(
                    new InitiatePaymentUseCase.Command(confirmedOrder.id(), IDEM_KEY));
            verify(notificationServicePort, never()).notifyOrderPaid(any(), any());
            verify(notificationServicePort, never()).notifyOrderCancelled(any(), any());
        }

        @Test
        void should_record_payment_rejected_metric() {
            service.initiatePayment(
                    new InitiatePaymentUseCase.Command(confirmedOrder.id(), IDEM_KEY));
            verify(metrics).recordPaymentRejected("gateway");
        }
    }

    // ── Gateway REJECTED (third attempt — auto-cancel) ────────────────────────

    @Nested
    class GatewayRejectedThirdAttempt {

        private Order orderWithTwoRejections;

        @BeforeEach
        void loadOrderAfterTwoRejections() {
            orderWithTwoRejections = confirmedOrderAfterTwoRejections(); // paymentAttempts=2
            when(orderRepository.findById(orderWithTwoRejections.id()))
                    .thenReturn(Optional.of(orderWithTwoRejections));
            when(paymentGatewayPort.requestPayment(any(), any()))
                    .thenReturn(new PaymentGatewayPort.Response(GW_REJECTED_ID, PaymentStatus.REJECTED));
        }

        @Test
        void should_cancel_order_on_third_rejection() {
            service.initiatePayment(
                    new InitiatePaymentUseCase.Command(orderWithTwoRejections.id(), IDEM_KEY));
            assertThat(orderWithTwoRejections.status()).isEqualTo(OrderStatus.CANCELLED);
        }

        @Test
        void should_report_max_attempts_reached() {
            service.initiatePayment(
                    new InitiatePaymentUseCase.Command(orderWithTwoRejections.id(), IDEM_KEY));
            assertThat(orderWithTwoRejections.hasReachedMaxPaymentAttempts()).isTrue();
        }

        @Test
        void should_send_cancelled_notification_on_auto_cancel() {
            service.initiatePayment(
                    new InitiatePaymentUseCase.Command(orderWithTwoRejections.id(), IDEM_KEY));
            verify(notificationServicePort).notifyOrderCancelled(
                    orderWithTwoRejections.customerId(), orderWithTwoRejections.id());
        }

        @Test
        void should_not_send_paid_notification_on_cancel() {
            service.initiatePayment(
                    new InitiatePaymentUseCase.Command(orderWithTwoRejections.id(), IDEM_KEY));
            verify(notificationServicePort, never()).notifyOrderPaid(any(), any());
        }
    }

    // ── Idempotency ───────────────────────────────────────────────────────────

    @Nested
    class Idempotency {

        @Test
        void should_return_cached_payment_without_calling_gateway() {
            Payment cached = approvedPayment(OrderId.generate());
            when(idempotencyService.findResult(IDEM_KEY))
                    .thenReturn(Optional.of(cached.id().value().toString()));
            when(paymentRepository.findById(cached.id())).thenReturn(Optional.of(cached));

            Payment result = service.initiatePayment(
                    new InitiatePaymentUseCase.Command(OrderId.generate(), IDEM_KEY));

            assertThat(result).isSameAs(cached);
            verify(paymentGatewayPort, never()).requestPayment(any(), any());
        }

        @Test
        void should_throw_PaymentNotFoundException_when_cached_id_is_stale() {
            String staleId = "00000000-0000-0000-0000-000000000099";
            when(idempotencyService.findResult(IDEM_KEY)).thenReturn(Optional.of(staleId));
            when(paymentRepository.findById(PaymentId.of(staleId))).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.initiatePayment(
                    new InitiatePaymentUseCase.Command(OrderId.generate(), IDEM_KEY)))
                    .isInstanceOf(PaymentNotFoundException.class);
        }
    }

    // ── Error paths ───────────────────────────────────────────────────────────

    @Nested
    class ErrorPaths {

        @Test
        void should_throw_OrderNotFoundException_when_order_does_not_exist() {
            OrderId missingId = OrderId.generate();
            when(orderRepository.findById(missingId)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.initiatePayment(
                    new InitiatePaymentUseCase.Command(missingId, IDEM_KEY)))
                    .isInstanceOf(OrderNotFoundException.class);
        }

        @Test
        void should_propagate_gateway_exception_without_persisting_payment() {
            Order confirmed = confirmedOrder();
            when(orderRepository.findById(confirmed.id())).thenReturn(Optional.of(confirmed));
            when(paymentGatewayPort.requestPayment(any(), any()))
                    .thenThrow(new PaymentGatewayException("Gateway unavailable"));

            assertThatThrownBy(() -> service.initiatePayment(
                    new InitiatePaymentUseCase.Command(confirmed.id(), IDEM_KEY)))
                    .isInstanceOf(PaymentGatewayException.class);

            verify(paymentRepository, never()).save(any());
        }

        @Test
        void should_not_save_idempotency_key_when_gateway_throws() {
            Order confirmed = confirmedOrder();
            when(orderRepository.findById(confirmed.id())).thenReturn(Optional.of(confirmed));
            when(paymentGatewayPort.requestPayment(any(), any()))
                    .thenThrow(new PaymentGatewayException("Gateway unavailable"));

            assertThatThrownBy(() -> service.initiatePayment(
                    new InitiatePaymentUseCase.Command(confirmed.id(), IDEM_KEY)))
                    .isInstanceOf(PaymentGatewayException.class);

            verify(idempotencyService, never()).saveResult(any(), any());
        }
    }
}
