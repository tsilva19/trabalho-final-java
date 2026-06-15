package br.com.marketplace.orderservice.application.usecase;

import br.com.marketplace.orderservice.domain.exception.CustomerBlockedException;
import br.com.marketplace.orderservice.domain.exception.CustomerNotFoundException;
import br.com.marketplace.orderservice.domain.exception.DuplicateActiveOrderException;
import br.com.marketplace.orderservice.domain.model.Order;
import br.com.marketplace.orderservice.domain.model.OrderStatus;
import br.com.marketplace.orderservice.domain.model.vo.CustomerId;
import br.com.marketplace.orderservice.domain.port.in.CreateOrderUseCase;
import br.com.marketplace.orderservice.domain.port.out.CustomerServicePort;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CreateOrderServiceTest {

    @Mock OrderRepository orderRepository;
    @Mock CustomerServicePort customerServicePort;

    private OrderMetrics metrics;
    private CreateOrderService service;

    private static final CustomerId CUSTOMER = CustomerId.of("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final CreateOrderUseCase.Command COMMAND = new CreateOrderUseCase.Command(CUSTOMER);

    @BeforeEach
    void setUp() {
        metrics = spy(new OrderMetrics(new SimpleMeterRegistry()));
        service = new CreateOrderService(orderRepository, customerServicePort, metrics);

        // Default: repository returns whatever order it receives (simulates DB save)
        when(orderRepository.save(any(Order.class)))
                .thenAnswer(inv -> inv.getArgument(0));
    }

    // ── Happy path ────────────────────────────────────────────────────────────

    @Nested
    class HappyPath {

        @BeforeEach
        void noActiveOrder() {
            when(orderRepository.existsActiveOrderForCustomer(CUSTOMER)).thenReturn(false);
        }

        @Test
        void should_create_order_with_pending_status() {
            Order result = service.createOrder(COMMAND);
            assertThat(result.status()).isEqualTo(OrderStatus.PENDING);
        }

        @Test
        void should_create_order_for_the_correct_customer() {
            Order result = service.createOrder(COMMAND);
            assertThat(result.customerId()).isEqualTo(CUSTOMER);
        }

        @Test
        void should_persist_the_new_order() {
            service.createOrder(COMMAND);
            verify(orderRepository).save(any(Order.class));
        }

        @Test
        void should_validate_customer_before_checking_duplicates() {
            var inOrder = inOrder(customerServicePort, orderRepository);
            service.createOrder(COMMAND);
            inOrder.verify(customerServicePort).validateActive(CUSTOMER);
            inOrder.verify(orderRepository).existsActiveOrderForCustomer(CUSTOMER);
        }

        @Test
        void should_record_order_created_metric() {
            service.createOrder(COMMAND);
            verify(metrics).recordOrderCreated();
        }
    }

    // ── Customer validation failures ──────────────────────────────────────────

    @Nested
    class CustomerValidationFailures {

        @Test
        void should_throw_CustomerBlockedException_when_customer_is_blocked() {
            doThrow(new CustomerBlockedException(CUSTOMER))
                    .when(customerServicePort).validateActive(CUSTOMER);

            assertThatThrownBy(() -> service.createOrder(COMMAND))
                    .isInstanceOf(CustomerBlockedException.class);
        }

        @Test
        void should_throw_CustomerNotFoundException_when_customer_does_not_exist() {
            doThrow(new CustomerNotFoundException(CUSTOMER))
                    .when(customerServicePort).validateActive(CUSTOMER);

            assertThatThrownBy(() -> service.createOrder(COMMAND))
                    .isInstanceOf(CustomerNotFoundException.class);
        }

        @Test
        void should_not_check_duplicates_when_customer_validation_fails() {
            doThrow(new CustomerBlockedException(CUSTOMER))
                    .when(customerServicePort).validateActive(CUSTOMER);

            assertThatThrownBy(() -> service.createOrder(COMMAND))
                    .isInstanceOf(CustomerBlockedException.class);

            verify(orderRepository, never()).existsActiveOrderForCustomer(any());
        }

        @Test
        void should_not_save_order_when_customer_validation_fails() {
            doThrow(new CustomerBlockedException(CUSTOMER))
                    .when(customerServicePort).validateActive(CUSTOMER);

            assertThatThrownBy(() -> service.createOrder(COMMAND))
                    .isInstanceOf(CustomerBlockedException.class);

            verify(orderRepository, never()).save(any());
        }

        @Test
        void should_not_record_metric_when_customer_validation_fails() {
            doThrow(new CustomerBlockedException(CUSTOMER))
                    .when(customerServicePort).validateActive(CUSTOMER);

            assertThatThrownBy(() -> service.createOrder(COMMAND))
                    .isInstanceOf(CustomerBlockedException.class);

            verify(metrics, never()).recordOrderCreated();
        }
    }

    // ── Duplicate active order ─────────────────────────────────────────────────

    @Nested
    class DuplicateActiveOrder {

        @BeforeEach
        void activeOrderExists() {
            when(orderRepository.existsActiveOrderForCustomer(CUSTOMER)).thenReturn(true);
        }

        @Test
        void should_throw_DuplicateActiveOrderException() {
            assertThatThrownBy(() -> service.createOrder(COMMAND))
                    .isInstanceOf(DuplicateActiveOrderException.class)
                    .hasMessageContaining(CUSTOMER.toString());
        }

        @Test
        void should_not_save_order_when_duplicate_exists() {
            assertThatThrownBy(() -> service.createOrder(COMMAND))
                    .isInstanceOf(DuplicateActiveOrderException.class);

            verify(orderRepository, never()).save(any());
        }

        @Test
        void should_not_record_metric_when_duplicate_exists() {
            assertThatThrownBy(() -> service.createOrder(COMMAND))
                    .isInstanceOf(DuplicateActiveOrderException.class);

            verify(metrics, never()).recordOrderCreated();
        }
    }
}
