package br.com.marketplace.orderservice.application.usecase;

import br.com.marketplace.orderservice.domain.exception.OrderNotFoundException;
import br.com.marketplace.orderservice.domain.model.Order;
import br.com.marketplace.orderservice.domain.model.OrderStatus;
import br.com.marketplace.orderservice.domain.model.vo.OrderId;
import br.com.marketplace.orderservice.domain.port.in.ConfirmOrderUseCase;
import br.com.marketplace.orderservice.domain.port.out.CatalogServicePort;
import br.com.marketplace.orderservice.domain.port.out.OrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ConfirmOrderService implements ConfirmOrderUseCase {

    private final OrderRepository orderRepository;
    private final CatalogServicePort catalogServicePort;
    private final IdempotencyService idempotencyService;
    private final OrderMetrics metrics;

    ConfirmOrderService(OrderRepository orderRepository,
                        CatalogServicePort catalogServicePort,
                        IdempotencyService idempotencyService,
                        OrderMetrics metrics) {
        this.orderRepository = orderRepository;
        this.catalogServicePort = catalogServicePort;
        this.idempotencyService = idempotencyService;
        this.metrics = metrics;
    }

    /**
     * Idempotency strategy: stored result is the order UUID string.
     * On a duplicate request the order is reloaded from DB by that ID —
     * no JSON serialisation in the application layer.
     *
     * Steps:
     * 1. Return early if the idempotency key was already processed.
     * 2. Load order — must be PENDING.
     * 3. Defensive check: order already CONFIRMED without matching key
     *    (handles partial failures where the key write failed after save).
     * 4. Snapshot prices from Catalog Service (ADR-002).
     * 5. PENDING → CONFIRMED (domain enforces ≥1 item).
     * 6. Persist and record idempotency entry.
     *
     * Note: Catalog Service calls sit inside the @Transactional boundary, keeping
     * a DB connection open during HTTP round-trips. Acceptable at this scale;
     * the production fix is to fetch prices before opening the transaction.
     */
    @Override
    @Transactional
    public Order confirmOrder(Command command) {

        // ── 1. Idempotency check ──────────────────────────────────────────────
        var cached = idempotencyService.findResult(command.idempotencyKey());
        if (cached.isPresent()) {
            OrderId cachedId = OrderId.of(cached.get());
            return orderRepository.findById(cachedId)
                    .orElseThrow(() -> new OrderNotFoundException(cachedId));
        }

        // ── 2. Load order ─────────────────────────────────────────────────────
        Order order = orderRepository.findById(command.orderId())
                .orElseThrow(() -> new OrderNotFoundException(command.orderId()));

        // ── 3. Defensive idempotency ──────────────────────────────────────────
        if (order.status() == OrderStatus.CONFIRMED) {
            idempotencyService.saveResult(command.idempotencyKey(), order.id().value().toString());
            return order;
        }

        // ── 4. Snapshot prices ────────────────────────────────────────────────
        order.items().forEach(item -> {
            CatalogServicePort.ProductDetails details =
                    catalogServicePort.getProduct(item.productId());
            order.applyItemPrice(item.productId(), details.price());
        });

        // ── 5. State transition ───────────────────────────────────────────────
        order.confirm();

        // ── 6. Persist ────────────────────────────────────────────────────────
        Order saved = orderRepository.save(order);
        idempotencyService.saveResult(command.idempotencyKey(), saved.id().value().toString());
        metrics.recordOrderConfirmed();

        return saved;
    }
}
