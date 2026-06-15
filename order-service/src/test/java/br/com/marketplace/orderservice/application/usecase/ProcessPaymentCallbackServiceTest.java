package br.com.marketplace.orderservice.application.usecase;

import br.com.marketplace.orderservice.domain.exception.OrderNotFoundException;
import br.com.marketplace.orderservice.domain.exception.PaymentNotFoundException;
import br.com.marketplace.orderservice.domain.model.Order;
import br.com.marketplace.orderservice.domain.model.OrderStatus;
import br.com.marketplace.orderservice.domain.model.Payment;
import br.com.marketplace.orderservice.domain.model.PaymentStatus;
import br.com.marketplace.orderservice.domain.model.vo.OrderId;
import br.com.marketplace.orderservice.domain.port.in.ProcessPaymentCallbackUseCase;
import br.com.marketplace.orderservice.domain.port.out.NotificationServicePort;
import br.com.marketplace.orderservice.domain.port.out.OrderRepository;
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
class ProcessPaymentCallbackServiceTest {

    @Mock PaymentRepository paymentRepository;
    @Mock OrderRepository orderRepository;
    @Mock NotificationServicePort notificationServicePort;
    @Mock IdempotencyService idempotencyService;

    private OrderMetrics metrics;
    private ProcessPaymentCallbackService service;

    private static final String IDEM_KEY      = "cb-key-001";
    private static final String GW_APPROVED   = "GW-APPROVED-CB";
    private static final String GW_REJECTED   = "GW-REJECTED-CB";

    @BeforeEach
    void setUp() {
        metrics = spy(new OrderMetrics(new SimpleMeterRegistry()));
        service = new ProcessPaymentCallbackService(
                paymentRepository, orderRepository,
                notificationServicePort, idempotencyService, metrics);

        when(idempotencyService.isAlreadyProcessed(IDEM_KEY)).thenReturn(false);
        when(paymentRepository.save(any(Payment.class))).thenAnswer(inv -> inv.getArgument(0));
        when(orderRepository.save(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    // ── APPROVED callback ─────────────────────────────────────────────────────

    @Nested
    class ApprovedCallback {

        private Order paymentPendingOrder;
        private Payment pendingPayment;

        @BeforeEach
        void loadPaymentPendingState() {
            paymentPendingOrder = paymentPendingOrder();             // PAYMENT_PENDING, attempts=0
            pendingPayment      = pendingPayment(paymentPendingOrder.id());
            when(paymentRepository.findById(pendingPayment.id()))
                    .thenReturn(Optional.of(pendingPayment));
            when(orderRepository.findById(paymentPendingOrder.id()))
                    .thenReturn(Optional.of(paymentPendingOrder));
        }

        private ProcessPaymentCallbackUseCase.Command approvedCommand() {
            return new ProcessPaymentCallbackUseCase.Command(
                    pendingPayment.id(), GW_APPROVED, PaymentStatus.APPROVED, IDEM_KEY);
        }

        @Test
        void should_approve_the_payment() {
            service.processCallback(approvedCommand());
            assertThat(pendingPayment.status()).isEqualTo(PaymentStatus.APPROVED);
            assertThat(pendingPayment.gatewayPaymentId()).isEqualTo(GW_APPROVED);
        }

        @Test
        void should_mark_order_as_paid() {
            service.processCallback(approvedCommand());
            assertThat(paymentPendingOrder.status()).isEqualTo(OrderStatus.PAID);
        }

        @Test
        void should_notify_order_paid() {
            service.processCallback(approvedCommand());
            verify(notificationServicePort).notifyOrderPaid(
                    paymentPendingOrder.customerId(), paymentPendingOrder.id());
        }

        @Test
        void should_not_notify_cancelled_on_approval() {
            service.processCallback(approvedCommand());
            verify(notificationServicePort, never()).notifyOrderCancelled(any(), any());
        }

        @Test
        void should_persist_payment_and_order() {
            service.processCallback(approvedCommand());
            verify(paymentRepository).save(pendingPayment);
            verify(orderRepository).save(paymentPendingOrder);
        }

        @Test
        void should_save_idempotency_key() {
            service.processCallback(approvedCommand());
            verify(idempotencyService).saveResult(eq(IDEM_KEY), anyString());
        }

        @Test
        void should_record_payment_approved_metric() {
            service.processCallback(approvedCommand());
            verify(metrics).recordPaymentApproved("callback");
        }
    }

    // ── REJECTED callback — first attempt ─────────────────────────────────────

    @Nested
    class RejectedCallbackFirstAttempt {

        private Order paymentPendingOrder;
        private Payment pendingPayment;

        @BeforeEach
        void loadFirstAttemptState() {
            paymentPendingOrder = paymentPendingOrder(); // PAYMENT_PENDING, attempts=0 → after reject: CONFIRMED, attempts=1
            pendingPayment      = pendingPayment(paymentPendingOrder.id());
            when(paymentRepository.findById(pendingPayment.id()))
                    .thenReturn(Optional.of(pendingPayment));
            when(orderRepository.findById(paymentPendingOrder.id()))
                    .thenReturn(Optional.of(paymentPendingOrder));
        }

        private ProcessPaymentCallbackUseCase.Command rejectedCommand() {
            return new ProcessPaymentCallbackUseCase.Command(
                    pendingPayment.id(), GW_REJECTED, PaymentStatus.REJECTED, IDEM_KEY);
        }

        @Test
        void should_reject_the_payment() {
            service.processCallback(rejectedCommand());
            assertThat(pendingPayment.status()).isEqualTo(PaymentStatus.REJECTED);
        }

        @Test
        void should_return_order_to_confirmed() {
            service.processCallback(rejectedCommand());
            assertThat(paymentPendingOrder.status()).isEqualTo(OrderStatus.CONFIRMED);
            assertThat(paymentPendingOrder.paymentAttempts()).isEqualTo(1);
        }

        @Test
        void should_not_send_any_notification_below_max_attempts() {
            service.processCallback(rejectedCommand());
            verify(notificationServicePort, never()).notifyOrderPaid(any(), any());
            verify(notificationServicePort, never()).notifyOrderCancelled(any(), any());
        }

        @Test
        void should_record_payment_rejected_metric() {
            service.processCallback(rejectedCommand());
            verify(metrics).recordPaymentRejected("callback");
        }
    }

    // ── REJECTED callback — third attempt (auto-cancel) ───────────────────────

    @Nested
    class RejectedCallbackThirdAttempt {

        private Order paymentPendingOrder;
        private Payment pendingPayment;

        @BeforeEach
        void loadThirdAttemptState() {
            // Build a CONFIRMED order that has already been rejected twice
            Order base = confirmedOrderAfterTwoRejections();
            base.startPayment(); // → PAYMENT_PENDING, paymentAttempts=2
            paymentPendingOrder = base;
            pendingPayment      = pendingPayment(paymentPendingOrder.id());

            when(paymentRepository.findById(pendingPayment.id()))
                    .thenReturn(Optional.of(pendingPayment));
            when(orderRepository.findById(paymentPendingOrder.id()))
                    .thenReturn(Optional.of(paymentPendingOrder));
        }

        private ProcessPaymentCallbackUseCase.Command rejectedCommand() {
            return new ProcessPaymentCallbackUseCase.Command(
                    pendingPayment.id(), GW_REJECTED, PaymentStatus.REJECTED, IDEM_KEY);
        }

        @Test
        void should_cancel_order_on_third_rejection() {
            service.processCallback(rejectedCommand());
            assertThat(paymentPendingOrder.status()).isEqualTo(OrderStatus.CANCELLED);
        }

        @Test
        void should_report_max_payment_attempts_reached() {
            service.processCallback(rejectedCommand());
            assertThat(paymentPendingOrder.hasReachedMaxPaymentAttempts()).isTrue();
        }

        @Test
        void should_notify_order_cancelled_on_auto_cancel() {
            service.processCallback(rejectedCommand());
            verify(notificationServicePort).notifyOrderCancelled(
                    paymentPendingOrder.customerId(), paymentPendingOrder.id());
        }

        @Test
        void should_not_notify_paid_on_auto_cancel() {
            service.processCallback(rejectedCommand());
            verify(notificationServicePort, never()).notifyOrderPaid(any(), any());
        }

        @Test
        void should_record_payment_exhausted_metric() {
            service.processCallback(rejectedCommand());
            verify(metrics).recordOrderCancelled("payment_exhausted");
        }
    }

    // ── Idempotency ───────────────────────────────────────────────────────────

    @Nested
    class Idempotency {

        @Test
        void should_ignore_duplicate_callback_without_loading_payment() {
            when(idempotencyService.isAlreadyProcessed(IDEM_KEY)).thenReturn(true);

            service.processCallback(new ProcessPaymentCallbackUseCase.Command(
                    pendingPayment(OrderId.generate()).id(),
                    GW_APPROVED, PaymentStatus.APPROVED, IDEM_KEY));

            verify(paymentRepository, never()).findById(any());
            verify(orderRepository, never()).findById(any());
            verify(paymentRepository, never()).save(any());
            verify(orderRepository, never()).save(any());
        }

        @Test
        void should_not_send_notification_on_duplicate_callback() {
            when(idempotencyService.isAlreadyProcessed(IDEM_KEY)).thenReturn(true);

            service.processCallback(new ProcessPaymentCallbackUseCase.Command(
                    pendingPayment(OrderId.generate()).id(),
                    GW_APPROVED, PaymentStatus.APPROVED, IDEM_KEY));

            verify(notificationServicePort, never()).notifyOrderPaid(any(), any());
            verify(notificationServicePort, never()).notifyOrderCancelled(any(), any());
        }
    }

    // ── Error paths ───────────────────────────────────────────────────────────

    @Nested
    class ErrorPaths {

        @Test
        void should_throw_PaymentNotFoundException_when_payment_not_found() {
            Payment phantom = pendingPayment(OrderId.generate());
            when(paymentRepository.findById(phantom.id())).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.processCallback(
                    new ProcessPaymentCallbackUseCase.Command(
                            phantom.id(), GW_APPROVED, PaymentStatus.APPROVED, IDEM_KEY)))
                    .isInstanceOf(PaymentNotFoundException.class);
        }

        @Test
        void should_throw_OrderNotFoundException_when_order_not_found_for_payment() {
            Order paymentPendingOrder = paymentPendingOrder();
            Payment pendingPayment    = pendingPayment(paymentPendingOrder.id());
            when(paymentRepository.findById(pendingPayment.id()))
                    .thenReturn(Optional.of(pendingPayment));
            when(orderRepository.findById(paymentPendingOrder.id())).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.processCallback(
                    new ProcessPaymentCallbackUseCase.Command(
                            pendingPayment.id(), GW_APPROVED, PaymentStatus.APPROVED, IDEM_KEY)))
                    .isInstanceOf(OrderNotFoundException.class);
        }

        @Test
        void should_not_save_idempotency_key_when_order_not_found() {
            Order paymentPendingOrder = paymentPendingOrder();
            Payment pendingPayment    = pendingPayment(paymentPendingOrder.id());
            when(paymentRepository.findById(pendingPayment.id()))
                    .thenReturn(Optional.of(pendingPayment));
            when(orderRepository.findById(paymentPendingOrder.id())).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.processCallback(
                    new ProcessPaymentCallbackUseCase.Command(
                            pendingPayment.id(), GW_APPROVED, PaymentStatus.APPROVED, IDEM_KEY)))
                    .isInstanceOf(OrderNotFoundException.class);

            verify(idempotencyService, never()).saveResult(any(), any());
        }
    }
}
