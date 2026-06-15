package br.com.marketplace.orderservice.application.usecase;

import br.com.marketplace.orderservice.domain.exception.OrderNotFoundException;
import br.com.marketplace.orderservice.domain.exception.PaymentNotFoundException;
import br.com.marketplace.orderservice.domain.model.Order;
import br.com.marketplace.orderservice.domain.model.OrderStatus;
import br.com.marketplace.orderservice.domain.model.Payment;
import br.com.marketplace.orderservice.domain.model.PaymentStatus;
import br.com.marketplace.orderservice.domain.port.in.ProcessPaymentCallbackUseCase;
import br.com.marketplace.orderservice.domain.port.out.NotificationServicePort;
import br.com.marketplace.orderservice.domain.port.out.OrderRepository;
import br.com.marketplace.orderservice.domain.port.out.PaymentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ProcessPaymentCallbackService implements ProcessPaymentCallbackUseCase {

    private static final Logger log = LoggerFactory.getLogger(ProcessPaymentCallbackService.class);

    // Sentinel value for void use cases: nothing meaningful to serialise.
    private static final String PROCESSED = "processed";

    private final PaymentRepository paymentRepository;
    private final OrderRepository orderRepository;
    private final NotificationServicePort notificationServicePort;
    private final IdempotencyService idempotencyService;
    private final OrderMetrics metrics;

    ProcessPaymentCallbackService(PaymentRepository paymentRepository,
                                  OrderRepository orderRepository,
                                  NotificationServicePort notificationServicePort,
                                  IdempotencyService idempotencyService,
                                  OrderMetrics metrics) {
        this.paymentRepository = paymentRepository;
        this.orderRepository = orderRepository;
        this.notificationServicePort = notificationServicePort;
        this.idempotencyService = idempotencyService;
        this.metrics = metrics;
    }

    /**
     * Callback processing flow:
     *
     *  1. Return immediately on duplicate key — guards against at-least-once delivery.
     *  2. Load Payment by paymentId.
     *  3. Load Order through payment.orderId().
     *  4. Apply callback status:
     *       APPROVED → payment.approve() + order.markPaid()
     *       REJECTED → payment.reject()  + order.rejectPayment()
     *                  (auto-cancels when paymentAttempts == MAX_PAYMENT_ATTEMPTS)
     *  5. Persist Payment + Order.
     *  6. Record idempotency entry (sentinel "processed").
     *  7. Fire-and-forget notification for terminal states.
     *
     * @Version on Payment + Order protects against two concurrent callbacks for the
     * same payment: the second receives ObjectOptimisticLockingFailureException → 409.
     */
    @Override
    @Transactional
    public void processCallback(Command command) {

        // ── 1. Idempotency check ──────────────────────────────────────────────
        if (idempotencyService.isAlreadyProcessed(command.idempotencyKey())) {
            log.debug("Callback idempotency key {} already processed — ignoring duplicate",
                    command.idempotencyKey());
            return;
        }

        // ── 2. Load Payment ───────────────────────────────────────────────────
        Payment payment = paymentRepository.findById(command.paymentId())
                .orElseThrow(() -> new PaymentNotFoundException(command.paymentId()));

        // ── 3. Load Order ─────────────────────────────────────────────────────
        Order order = orderRepository.findById(payment.orderId())
                .orElseThrow(() -> new OrderNotFoundException(payment.orderId()));

        // ── 4. Apply callback status ──────────────────────────────────────────
        if (command.callbackStatus() == PaymentStatus.APPROVED) {
            payment.approve(command.gatewayPaymentId());
            order.markPaid();
            metrics.recordPaymentApproved("callback");

        } else if (command.callbackStatus() == PaymentStatus.REJECTED) {
            payment.reject(command.gatewayPaymentId());
            order.rejectPayment();
            metrics.recordPaymentRejected("callback");

        } else {
            log.warn("Unexpected callback status {} for payment {} — ignoring",
                    command.callbackStatus(), command.paymentId());
            return;
        }

        // ── 5. Persist ────────────────────────────────────────────────────────
        paymentRepository.save(payment);
        Order savedOrder = orderRepository.save(order);

        if (savedOrder.status() == OrderStatus.CANCELLED) {
            metrics.recordOrderCancelled("payment_exhausted");
        }

        // ── 6. Idempotency entry ──────────────────────────────────────────────
        idempotencyService.saveResult(command.idempotencyKey(), PROCESSED);

        // ── 7. Fire-and-forget notifications ──────────────────────────────────
        notifyIfTerminal(savedOrder);
    }

    private void notifyIfTerminal(Order order) {
        switch (order.status()) {
            case PAID      -> notificationServicePort.notifyOrderPaid(order.customerId(), order.id());
            case CANCELLED -> notificationServicePort.notifyOrderCancelled(order.customerId(), order.id());
            default        -> { /* CONFIRMED: another payment attempt is still possible */ }
        }
    }
}
