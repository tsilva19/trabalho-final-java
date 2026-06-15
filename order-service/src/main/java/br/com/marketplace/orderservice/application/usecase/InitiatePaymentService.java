package br.com.marketplace.orderservice.application.usecase;

import br.com.marketplace.orderservice.domain.exception.OrderNotFoundException;
import br.com.marketplace.orderservice.domain.exception.PaymentNotFoundException;
import br.com.marketplace.orderservice.domain.model.Order;
import br.com.marketplace.orderservice.domain.model.OrderStatus;
import br.com.marketplace.orderservice.domain.model.Payment;
import br.com.marketplace.orderservice.domain.model.PaymentStatus;
import br.com.marketplace.orderservice.domain.model.vo.PaymentId;
import br.com.marketplace.orderservice.domain.port.in.InitiatePaymentUseCase;
import br.com.marketplace.orderservice.domain.port.out.NotificationServicePort;
import br.com.marketplace.orderservice.domain.port.out.OrderRepository;
import br.com.marketplace.orderservice.domain.port.out.PaymentGatewayPort;
import br.com.marketplace.orderservice.domain.port.out.PaymentRepository;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class InitiatePaymentService implements InitiatePaymentUseCase {

    private final OrderRepository orderRepository;
    private final PaymentRepository paymentRepository;
    private final PaymentGatewayPort paymentGatewayPort;
    private final NotificationServicePort notificationServicePort;
    private final IdempotencyService idempotencyService;
    private final OrderMetrics metrics;

    InitiatePaymentService(OrderRepository orderRepository,
                           PaymentRepository paymentRepository,
                           PaymentGatewayPort paymentGatewayPort,
                           NotificationServicePort notificationServicePort,
                           IdempotencyService idempotencyService,
                           OrderMetrics metrics) {
        this.orderRepository = orderRepository;
        this.paymentRepository = paymentRepository;
        this.paymentGatewayPort = paymentGatewayPort;
        this.notificationServicePort = notificationServicePort;
        this.idempotencyService = idempotencyService;
        this.metrics = metrics;
    }

    /**
     * Payment initiation flow:
     *
     *  1. Return early on duplicate idempotency key — no gateway re-call.
     *  2. Load order — must be CONFIRMED.
     *  3. Create a transient Payment aggregate (PENDING status).
     *  4. Call the gateway synchronously.
     *     If PaymentGatewayException is thrown the transaction rolls back cleanly:
     *     no Payment row is inserted, the Order stays CONFIRMED, the caller can
     *     retry with the same idempotency key.
     *  5. order.startPayment()  → CONFIRMED → PAYMENT_PENDING
     *     Then apply synchronous response:
     *       APPROVED → payment.approve()  + order.markPaid()
     *       REJECTED → payment.reject()   + order.rejectPayment()
     *                  (auto-cancels when paymentAttempts reaches MAX)
     *  6. Persist Payment and Order in one flush.
     *  7. Record idempotency result (Payment UUID string).
     *  8. Fire-and-forget notification for terminal states.
     *
     * Trade-off: gateway call is inside the @Transactional boundary. See
     * ConfirmOrderService for the same caveat and the production fix (Outbox).
     */
    @Override
    @Transactional
    public Payment initiatePayment(Command command) {
        Timer.Sample sample = metrics.startTimer();
        try {
            return doInitiatePayment(command);
        } finally {
            sample.stop(metrics.paymentInitiationTimer);
        }
    }

    private Payment doInitiatePayment(Command command) {

        // ── 1. Idempotency check ──────────────────────────────────────────────
        var cached = idempotencyService.findResult(command.idempotencyKey());
        if (cached.isPresent()) {
            PaymentId cachedId = PaymentId.of(cached.get());
            return paymentRepository.findById(cachedId)
                    .orElseThrow(() -> new PaymentNotFoundException(cachedId));
        }

        // ── 2. Load order ─────────────────────────────────────────────────────
        Order order = orderRepository.findById(command.orderId())
                .orElseThrow(() -> new OrderNotFoundException(command.orderId()));

        // ── 3. Build transient Payment ────────────────────────────────────────
        Payment payment = Payment.create(order.id(), order.totalAmount());

        // ── 4. Call gateway ───────────────────────────────────────────────────
        PaymentGatewayPort.Response gwResponse =
                paymentGatewayPort.requestPayment(order.id(), payment.amount());
        metrics.recordPaymentInitiated();

        // ── 5. Apply gateway response to domain aggregates ────────────────────
        order.startPayment();

        if (gwResponse.status() == PaymentStatus.APPROVED) {
            payment.approve(gwResponse.gatewayPaymentId());
            order.markPaid();
            metrics.recordPaymentApproved("gateway");
        } else {
            payment.reject(gwResponse.gatewayPaymentId());
            order.rejectPayment();
            metrics.recordPaymentRejected("gateway");
        }

        // ── 6. Persist ────────────────────────────────────────────────────────
        Payment saved      = paymentRepository.save(payment);
        Order   savedOrder = orderRepository.save(order);

        // ── 7. Idempotency entry ──────────────────────────────────────────────
        idempotencyService.saveResult(command.idempotencyKey(), saved.id().value().toString());

        // ── 8. Fire-and-forget notifications ──────────────────────────────────
        notifyIfTerminal(savedOrder);

        return saved;
    }

    private void notifyIfTerminal(Order order) {
        switch (order.status()) {
            case PAID      -> notificationServicePort.notifyOrderPaid(order.customerId(), order.id());
            case CANCELLED -> notificationServicePort.notifyOrderCancelled(order.customerId(), order.id());
            default        -> { /* CONFIRMED: another attempt is still possible */ }
        }
    }
}
