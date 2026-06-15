package br.com.marketplace.orderservice;

import br.com.marketplace.orderservice.infrastructure.adapter.in.web.dto.AddItemRequest;
import br.com.marketplace.orderservice.infrastructure.adapter.in.web.dto.CreateOrderRequest;
import br.com.marketplace.orderservice.infrastructure.adapter.in.web.dto.OrderResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.DefaultResponseErrorHandler;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration tests for OrderController covering the full HTTP stack:
 * security filter → controller → use cases → persistence (Testcontainers) → WireMock.
 *
 * Every test starts with a clean database (truncated by IntegrationTestBase.@BeforeEach).
 * WireMock default stubs: all customers ACTIVE, all products AVAILABLE @ BRL 99.90,
 * all payments APPROVED, all notifications 204.
 */
class OrderControllerIT extends IntegrationTestBase {

    private static final String CUSTOMER_A = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final String CUSTOMER_B = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb";
    private static final String PRODUCT_A  = "PROD-INT-A";
    private static final String PRODUCT_B  = "PROD-INT-B";

    @BeforeEach
    void suppressExceptionOnErrorStatus() {
        // All assertions use the status code; we don't want RestTemplate to throw.
        restTemplate.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) { return false; }
        });
    }

    // ── Typed helpers (success paths) ─────────────────────────────────────────

    private ResponseEntity<OrderResponse> postOrder(String customerId) {
        return restTemplate.exchange(
                url("/api/v1/orders"), HttpMethod.POST,
                request(new CreateOrderRequest(customerId)), OrderResponse.class);
    }

    /** Creates an order and asserts 201; returns the order UUID. */
    private String createOrder(String customerId) {
        ResponseEntity<OrderResponse> resp = postOrder(customerId);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return resp.getBody().id();
    }

    private ResponseEntity<OrderResponse> postItem(String orderId, String productId,
                                                    String name, int qty) {
        return restTemplate.exchange(
                url("/api/v1/orders/" + orderId + "/items"), HttpMethod.POST,
                request(new AddItemRequest(productId, name, qty)), OrderResponse.class);
    }

    private ResponseEntity<OrderResponse> postConfirm(String orderId, String idemKey) {
        return restTemplate.exchange(
                url("/api/v1/orders/" + orderId + "/confirm"), HttpMethod.POST,
                new HttpEntity<>(headersWithIdemKey(idemKey)), OrderResponse.class);
    }

    private ResponseEntity<OrderResponse> deleteOrder(String orderId) {
        return restTemplate.exchange(
                url("/api/v1/orders/" + orderId), HttpMethod.DELETE,
                request(), OrderResponse.class);
    }

    private ResponseEntity<OrderResponse> getOrder(String orderId) {
        return restTemplate.exchange(
                url("/api/v1/orders/" + orderId), HttpMethod.GET,
                request(), OrderResponse.class);
    }

    /** Error-path exchange — returns raw String body to avoid JSON parse issues. */
    private ResponseEntity<String> exchange(String path, HttpMethod method, Object body) {
        return restTemplate.exchange(url(path), method,
                body == null ? request() : request(body), String.class);
    }

    private ResponseEntity<String> exchangeWithIdemKey(String path, HttpMethod method,
                                                        String idemKey) {
        return restTemplate.exchange(url(path), method,
                new HttpEntity<>(headersWithIdemKey(idemKey)), String.class);
    }

    private HttpHeaders headersWithIdemKey(String key) {
        HttpHeaders h = authHeaders();
        h.set("Idempotency-Key", key);
        return h;
    }

    /** Full flow: create → add item → confirm. Returns orderId. */
    private String createConfirmedOrder(String customerId, String productId) {
        String orderId = createOrder(customerId);
        postItem(orderId, productId, "Integration Product", 2);
        postConfirm(orderId, UUID.randomUUID().toString());
        return orderId;
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Create order
    // ═══════════════════════════════════════════════════════════════════════════

    @Nested
    class CreateOrder {

        @Test
        void should_return_201_with_location_header() {
            ResponseEntity<OrderResponse> resp = postOrder(CUSTOMER_A);

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
            assertThat(resp.getHeaders().getLocation()).isNotNull();
            assertThat(resp.getHeaders().getLocation().toString()).contains("/api/v1/orders/");
        }

        @Test
        void should_create_order_in_pending_status_for_active_customer() {
            ResponseEntity<OrderResponse> resp = postOrder(CUSTOMER_A);

            OrderResponse body = resp.getBody();
            assertThat(body.status()).isEqualTo("PENDING");
            assertThat(body.customerId()).isEqualTo(CUSTOMER_A);
            assertThat(body.items()).isEmpty();
            assertThat(body.paymentAttempts()).isZero();
            assertThat(body.id()).isNotBlank();
        }

        @Test
        void should_return_422_when_customer_is_blocked() {
            stubCustomerBlocked(CUSTOMER_A);

            ResponseEntity<String> resp = exchange("/api/v1/orders", HttpMethod.POST,
                    new CreateOrderRequest(CUSTOMER_A));

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        }

        @Test
        void should_return_404_when_customer_does_not_exist() {
            stubCustomerNotFound(CUSTOMER_A);

            ResponseEntity<String> resp = exchange("/api/v1/orders", HttpMethod.POST,
                    new CreateOrderRequest(CUSTOMER_A));

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        }

        @Test
        void should_return_409_when_customer_already_has_an_active_order() {
            createOrder(CUSTOMER_A); // first order succeeds

            ResponseEntity<String> resp = exchange("/api/v1/orders", HttpMethod.POST,
                    new CreateOrderRequest(CUSTOMER_A));

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        }

        @Test
        void should_return_400_when_customer_id_is_not_a_valid_uuid() {
            ResponseEntity<String> resp = exchange("/api/v1/orders", HttpMethod.POST,
                    new CreateOrderRequest("not-a-valid-uuid"));

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        }

        @Test
        void should_return_rfc7807_problem_detail_on_blocked_customer() {
            stubCustomerBlocked(CUSTOMER_A);

            ResponseEntity<String> resp = exchange("/api/v1/orders", HttpMethod.POST,
                    new CreateOrderRequest(CUSTOMER_A));

            // RFC 7807 requires at least "status" and "title" fields
            assertThat(resp.getBody()).contains("\"status\"");
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Add item
    // ═══════════════════════════════════════════════════════════════════════════

    @Nested
    class AddItem {

        @Test
        void should_add_item_and_return_200_with_updated_order() {
            String orderId = createOrder(CUSTOMER_A);

            ResponseEntity<OrderResponse> resp = postItem(orderId, PRODUCT_A, "Widget", 3);

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(resp.getBody().items()).hasSize(1);
            assertThat(resp.getBody().items().get(0).productId()).isEqualTo(PRODUCT_A);
            assertThat(resp.getBody().items().get(0).quantity()).isEqualTo(3);
        }

        @Test
        void should_increment_quantity_when_same_product_added_twice() {
            String orderId = createOrder(CUSTOMER_A);
            postItem(orderId, PRODUCT_A, "Widget", 2);

            ResponseEntity<OrderResponse> resp = postItem(orderId, PRODUCT_A, "Widget", 3);

            assertThat(resp.getBody().items()).hasSize(1);
            assertThat(resp.getBody().items().get(0).quantity()).isEqualTo(5);
        }

        @Test
        void should_keep_two_distinct_products_as_separate_items() {
            String orderId = createOrder(CUSTOMER_A);
            postItem(orderId, PRODUCT_A, "Widget", 1);

            ResponseEntity<OrderResponse> resp = postItem(orderId, PRODUCT_B, "Gadget", 1);

            assertThat(resp.getBody().items()).hasSize(2);
        }

        @Test
        void should_return_404_when_order_does_not_exist() {
            ResponseEntity<String> resp = restTemplate.exchange(
                    url("/api/v1/orders/" + UUID.randomUUID() + "/items"),
                    HttpMethod.POST,
                    request(new AddItemRequest(PRODUCT_A, "X", 1)), String.class);

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        }

        @Test
        void should_return_409_when_order_is_not_in_pending_state() {
            String orderId = createConfirmedOrder(CUSTOMER_A, PRODUCT_A);

            ResponseEntity<String> resp = restTemplate.exchange(
                    url("/api/v1/orders/" + orderId + "/items"), HttpMethod.POST,
                    request(new AddItemRequest(PRODUCT_B, "Extra", 1)), String.class);

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Confirm order
    // ═══════════════════════════════════════════════════════════════════════════

    @Nested
    class ConfirmOrder {

        @Test
        void should_confirm_and_snapshot_price_from_catalog() {
            stubProductAvailable(PRODUCT_A, new BigDecimal("149.90"));
            String orderId = createOrder(CUSTOMER_A);
            postItem(orderId, PRODUCT_A, "Sneaker Pro", 2);

            ResponseEntity<OrderResponse> resp = postConfirm(orderId, UUID.randomUUID().toString());

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
            OrderResponse body = resp.getBody();
            assertThat(body.status()).isEqualTo("CONFIRMED");
            assertThat(body.items().get(0).unitPrice().amount())
                    .isEqualByComparingTo("149.90");
            // 2 × 149.90 = 299.80
            assertThat(body.totalAmount().amount())
                    .isEqualByComparingTo("299.80");
        }

        @Test
        void should_return_422_when_product_is_unavailable_during_confirmation() {
            String orderId = createOrder(CUSTOMER_A);
            postItem(orderId, PRODUCT_A, "Sold Out Item", 1);
            stubProductUnavailable422(PRODUCT_A);

            ResponseEntity<String> resp = exchangeWithIdemKey(
                    "/api/v1/orders/" + orderId + "/confirm",
                    HttpMethod.POST, UUID.randomUUID().toString());

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        }

        @Test
        void should_return_idempotent_confirmed_order_on_duplicate_key() {
            String orderId = createOrder(CUSTOMER_A);
            postItem(orderId, PRODUCT_A, "Widget", 1);
            String idemKey = UUID.randomUUID().toString();

            // First call
            ResponseEntity<OrderResponse> first = postConfirm(orderId, idemKey);
            assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(first.getBody().status()).isEqualTo("CONFIRMED");

            // Second call with same key — must return same result without error
            ResponseEntity<OrderResponse> second = postConfirm(orderId, idemKey);
            assertThat(second.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(second.getBody().id()).isEqualTo(first.getBody().id());
            assertThat(second.getBody().status()).isEqualTo("CONFIRMED");
        }

        @Test
        void should_return_400_when_idempotency_key_header_is_absent() {
            String orderId = createOrder(CUSTOMER_A);
            postItem(orderId, PRODUCT_A, "Widget", 1);

            ResponseEntity<String> resp = exchange(
                    "/api/v1/orders/" + orderId + "/confirm", HttpMethod.POST, null);

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        }

        @Test
        void should_return_409_when_order_is_in_cancelled_state() {
            String orderId = createOrder(CUSTOMER_A);
            deleteOrder(orderId); // → CANCELLED

            ResponseEntity<String> resp = exchangeWithIdemKey(
                    "/api/v1/orders/" + orderId + "/confirm",
                    HttpMethod.POST, UUID.randomUUID().toString());

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Cancel order
    // ═══════════════════════════════════════════════════════════════════════════

    @Nested
    class CancelOrder {

        @Test
        void should_cancel_pending_order_and_return_cancelled_status() {
            String orderId = createOrder(CUSTOMER_A);

            ResponseEntity<OrderResponse> resp = deleteOrder(orderId);

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(resp.getBody().status()).isEqualTo("CANCELLED");
        }

        @Test
        void should_cancel_confirmed_order() {
            String orderId = createConfirmedOrder(CUSTOMER_A, PRODUCT_A);

            ResponseEntity<OrderResponse> resp = deleteOrder(orderId);

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(resp.getBody().status()).isEqualTo("CANCELLED");
        }

        @Test
        void should_return_409_when_cancelling_already_cancelled_order() {
            String orderId = createOrder(CUSTOMER_A);
            deleteOrder(orderId); // cancel once

            ResponseEntity<String> resp = exchange(
                    "/api/v1/orders/" + orderId, HttpMethod.DELETE, null);

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        }

        @Test
        void should_return_404_when_order_not_found() {
            ResponseEntity<String> resp = exchange(
                    "/api/v1/orders/" + UUID.randomUUID(), HttpMethod.DELETE, null);

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Get order
    // ═══════════════════════════════════════════════════════════════════════════

    @Nested
    class GetOrder {

        @Test
        void should_return_order_by_id() {
            String orderId = createOrder(CUSTOMER_A);

            ResponseEntity<OrderResponse> resp = getOrder(orderId);

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(resp.getBody().id()).isEqualTo(orderId);
            assertThat(resp.getBody().customerId()).isEqualTo(CUSTOMER_A);
        }

        @Test
        void should_return_404_when_order_does_not_exist() {
            ResponseEntity<String> resp = restTemplate.exchange(
                    url("/api/v1/orders/" + UUID.randomUUID()), HttpMethod.GET,
                    request(), String.class);

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // List by customer
    // ═══════════════════════════════════════════════════════════════════════════

    @Nested
    class ListByCustomer {

        @Test
        void should_return_list_of_orders_for_customer() {
            createOrder(CUSTOMER_A);

            ResponseEntity<List<OrderResponse>> resp = restTemplate.exchange(
                    url("/api/v1/orders?customerId=" + CUSTOMER_A), HttpMethod.GET,
                    request(), new ParameterizedTypeReference<>() {});

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(resp.getBody()).hasSize(1);
            assertThat(resp.getBody().get(0).customerId()).isEqualTo(CUSTOMER_A);
        }

        @Test
        void should_return_empty_list_when_customer_has_no_orders() {
            ResponseEntity<List<OrderResponse>> resp = restTemplate.exchange(
                    url("/api/v1/orders?customerId=" + CUSTOMER_B), HttpMethod.GET,
                    request(), new ParameterizedTypeReference<>() {});

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(resp.getBody()).isEmpty();
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Full happy-path flow
    // ═══════════════════════════════════════════════════════════════════════════

    @Nested
    class FullHappyPathFlow {

        @Test
        void should_drive_order_from_pending_to_confirmed_with_price_snapshot() {
            stubProductAvailable(PRODUCT_A, new BigDecimal("50.00"));

            // Step 1: Create
            String orderId = createOrder(CUSTOMER_A);
            assertThat(getOrder(orderId).getBody().status()).isEqualTo("PENDING");

            // Step 2: Add two units
            postItem(orderId, PRODUCT_A, "Widget", 3);
            assertThat(getOrder(orderId).getBody().items()).hasSize(1);

            // Step 3: Confirm — prices fetched from WireMock
            ResponseEntity<OrderResponse> confirmed =
                    postConfirm(orderId, UUID.randomUUID().toString());
            assertThat(confirmed.getStatusCode()).isEqualTo(HttpStatus.OK);

            OrderResponse body = confirmed.getBody();
            assertThat(body.status()).isEqualTo("CONFIRMED");
            assertThat(body.items().get(0).unitPrice().amount())
                    .isEqualByComparingTo("50.00");
            assertThat(body.totalAmount().amount())
                    .isEqualByComparingTo("150.00"); // 3 × 50.00
        }
    }
}
