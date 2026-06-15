package br.com.marketplace.orderservice.application.usecase;

import br.com.marketplace.orderservice.domain.exception.OrderNotFoundException;
import br.com.marketplace.orderservice.domain.exception.ProductUnavailableException;
import br.com.marketplace.orderservice.domain.model.Order;
import br.com.marketplace.orderservice.domain.model.OrderStatus;
import br.com.marketplace.orderservice.domain.model.vo.Money;
import br.com.marketplace.orderservice.domain.model.vo.OrderId;
import br.com.marketplace.orderservice.domain.port.in.ConfirmOrderUseCase;
import br.com.marketplace.orderservice.domain.port.out.CatalogServicePort;
import br.com.marketplace.orderservice.domain.port.out.OrderRepository;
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
class ConfirmOrderServiceTest {

    @Mock OrderRepository orderRepository;
    @Mock CatalogServicePort catalogServicePort;
    @Mock IdempotencyService idempotencyService;

    private OrderMetrics metrics;
    private ConfirmOrderService service;

    private static final String IDEM_KEY = "key-confirm-001";

    @BeforeEach
    void setUp() {
        metrics = spy(new OrderMetrics(new SimpleMeterRegistry()));
        service = new ConfirmOrderService(orderRepository, catalogServicePort, idempotencyService, metrics);

        // Default: no cached key
        when(idempotencyService.findResult(IDEM_KEY)).thenReturn(Optional.empty());
        // Default: save returns the argument (simulates DB flush)
        when(orderRepository.save(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    // ── Happy path ────────────────────────────────────────────────────────────

    @Nested
    class HappyPath {

        private Order pendingOrder;

        @BeforeEach
        void loadPendingOrder() {
            pendingOrder = pendingOrderWithItem(); // PROD-A, qty=2, no price yet
            when(orderRepository.findById(pendingOrder.id())).thenReturn(Optional.of(pendingOrder));
            when(catalogServicePort.getProduct(PRODUCT_A))
                    .thenReturn(new CatalogServicePort.ProductDetails(PRODUCT_A, "Product A", PRICE_10));
        }

        @Test
        void should_transition_order_to_confirmed() {
            Order result = service.confirmOrder(new ConfirmOrderUseCase.Command(pendingOrder.id(), IDEM_KEY));
            assertThat(result.status()).isEqualTo(OrderStatus.CONFIRMED);
        }

        @Test
        void should_snapshot_price_from_catalog() {
            service.confirmOrder(new ConfirmOrderUseCase.Command(pendingOrder.id(), IDEM_KEY));
            assertThat(pendingOrder.items().get(0).unitPrice()).isEqualTo(PRICE_10);
        }

        @Test
        void should_fetch_price_for_each_item() {
            Order twoItemOrder = pendingOrderWithTwoItems(); // PROD-A + PROD-B
            when(orderRepository.findById(twoItemOrder.id())).thenReturn(Optional.of(twoItemOrder));
            when(catalogServicePort.getProduct(PRODUCT_A))
                    .thenReturn(new CatalogServicePort.ProductDetails(PRODUCT_A, "Product A", PRICE_10));
            when(catalogServicePort.getProduct(PRODUCT_B))
                    .thenReturn(new CatalogServicePort.ProductDetails(PRODUCT_B, "Product B", PRICE_5));

            service.confirmOrder(new ConfirmOrderUseCase.Command(twoItemOrder.id(), IDEM_KEY));

            verify(catalogServicePort).getProduct(PRODUCT_A);
            verify(catalogServicePort).getProduct(PRODUCT_B);
        }

        @Test
        void should_persist_confirmed_order() {
            service.confirmOrder(new ConfirmOrderUseCase.Command(pendingOrder.id(), IDEM_KEY));
            verify(orderRepository).save(pendingOrder);
        }

        @Test
        void should_save_idempotency_key_after_confirmation() {
            service.confirmOrder(new ConfirmOrderUseCase.Command(pendingOrder.id(), IDEM_KEY));
            verify(idempotencyService).saveResult(eq(IDEM_KEY), anyString());
        }

        @Test
        void should_record_confirmed_metric() {
            service.confirmOrder(new ConfirmOrderUseCase.Command(pendingOrder.id(), IDEM_KEY));
            verify(metrics).recordOrderConfirmed();
        }

        @Test
        void should_compute_correct_total_after_price_snapshot() {
            Order result = service.confirmOrder(new ConfirmOrderUseCase.Command(pendingOrder.id(), IDEM_KEY));
            // PROD-A: qty=2, price=10.00 → total=20.00
            assertThat(result.totalAmount()).isEqualTo(Money.ofBRL("20.00"));
        }
    }

    // ── Idempotency ───────────────────────────────────────────────────────────

    @Nested
    class Idempotency {

        @Test
        void should_return_cached_order_without_re_confirming() {
            Order existingConfirmed = confirmedOrder();
            String cachedId = existingConfirmed.id().value().toString();
            when(idempotencyService.findResult(IDEM_KEY)).thenReturn(Optional.of(cachedId));
            when(orderRepository.findById(existingConfirmed.id())).thenReturn(Optional.of(existingConfirmed));

            Order result = service.confirmOrder(
                    new ConfirmOrderUseCase.Command(existingConfirmed.id(), IDEM_KEY));

            assertThat(result).isSameAs(existingConfirmed);
        }

        @Test
        void should_not_call_catalog_on_duplicate_key() {
            Order existingConfirmed = confirmedOrder();
            when(idempotencyService.findResult(IDEM_KEY))
                    .thenReturn(Optional.of(existingConfirmed.id().value().toString()));
            when(orderRepository.findById(existingConfirmed.id())).thenReturn(Optional.of(existingConfirmed));

            service.confirmOrder(new ConfirmOrderUseCase.Command(existingConfirmed.id(), IDEM_KEY));

            verify(catalogServicePort, never()).getProduct(any());
        }

        @Test
        void should_not_record_metric_on_duplicate_key() {
            Order existingConfirmed = confirmedOrder();
            when(idempotencyService.findResult(IDEM_KEY))
                    .thenReturn(Optional.of(existingConfirmed.id().value().toString()));
            when(orderRepository.findById(existingConfirmed.id())).thenReturn(Optional.of(existingConfirmed));

            service.confirmOrder(new ConfirmOrderUseCase.Command(existingConfirmed.id(), IDEM_KEY));

            verify(metrics, never()).recordOrderConfirmed();
        }

        @Test
        void should_throw_OrderNotFoundException_when_cached_order_id_is_stale() {
            String staleId = "00000000-0000-0000-0000-000000000099";
            when(idempotencyService.findResult(IDEM_KEY)).thenReturn(Optional.of(staleId));
            when(orderRepository.findById(OrderId.of(staleId))).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.confirmOrder(
                    new ConfirmOrderUseCase.Command(OrderId.generate(), IDEM_KEY)))
                    .isInstanceOf(OrderNotFoundException.class);
        }

        @Test
        void should_handle_defensive_idempotency_when_order_already_confirmed_without_key() {
            // Scenario: previous attempt confirmed the order but failed to save the key
            Order alreadyConfirmed = confirmedOrder();
            when(orderRepository.findById(alreadyConfirmed.id())).thenReturn(Optional.of(alreadyConfirmed));

            Order result = service.confirmOrder(
                    new ConfirmOrderUseCase.Command(alreadyConfirmed.id(), IDEM_KEY));

            assertThat(result.status()).isEqualTo(OrderStatus.CONFIRMED);
            verify(idempotencyService).saveResult(IDEM_KEY, alreadyConfirmed.id().value().toString());
            verify(metrics, never()).recordOrderConfirmed();
        }
    }

    // ── Error paths ───────────────────────────────────────────────────────────

    @Nested
    class ErrorPaths {

        @Test
        void should_throw_OrderNotFoundException_when_order_does_not_exist() {
            OrderId missingId = OrderId.generate();
            when(orderRepository.findById(missingId)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.confirmOrder(
                    new ConfirmOrderUseCase.Command(missingId, IDEM_KEY)))
                    .isInstanceOf(OrderNotFoundException.class);
        }

        @Test
        void should_propagate_catalog_exception_without_saving() {
            Order pending = pendingOrderWithItem();
            when(orderRepository.findById(pending.id())).thenReturn(Optional.of(pending));
            when(catalogServicePort.getProduct(PRODUCT_A))
                    .thenThrow(new ProductUnavailableException(PRODUCT_A));

            assertThatThrownBy(() -> service.confirmOrder(
                    new ConfirmOrderUseCase.Command(pending.id(), IDEM_KEY)))
                    .isInstanceOf(ProductUnavailableException.class);

            verify(orderRepository, never()).save(any());
        }

        @Test
        void should_not_save_idempotency_key_when_catalog_fails() {
            Order pending = pendingOrderWithItem();
            when(orderRepository.findById(pending.id())).thenReturn(Optional.of(pending));
            when(catalogServicePort.getProduct(PRODUCT_A))
                    .thenThrow(new ProductUnavailableException(PRODUCT_A));

            assertThatThrownBy(() -> service.confirmOrder(
                    new ConfirmOrderUseCase.Command(pending.id(), IDEM_KEY)))
                    .isInstanceOf(ProductUnavailableException.class);

            verify(idempotencyService, never()).saveResult(any(), any());
        }
    }
}
