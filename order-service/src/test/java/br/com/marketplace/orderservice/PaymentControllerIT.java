package br.com.marketplace.orderservice;

import br.com.marketplace.orderservice.infrastructure.adapter.in.web.dto.AddItemRequest;
import br.com.marketplace.orderservice.infrastructure.adapter.in.web.dto.CreateOrderRequest;
import br.com.marketplace.orderservice.infrastructure.adapter.in.web.dto.InitiatePaymentRequest;
import br.com.marketplace.orderservice.infrastructure.adapter.in.web.dto.OrderResponse;
import br.com.marketplace.orderservice.infrastructure.adapter.in.web.dto.PaymentCallbackRequest;
import br.com.marketplace.orderservice.infrastructure.adapter.in.web.dto.PaymentResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.DefaultResponseErrorHandler;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration tests for PaymentController covering the payment lifecycle:
 * initiation (sync gateway), 3-rejection auto-cancel, idempotency, and async callback.
 *
 * Database is truncated before every test by IntegrationTestBase.@BeforeEach.
 * WireMock default stubs: customers ACTIVE, products AVAILABLE @ 99.90, gateway APPROVED.
 */
class PaymentControllerIT extends IntegrationTestBase {

    private static final String CUSTOMER_A = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final String PRODUCT_A  = "PROD-PAY-A";

    @BeforeEach
    void suppressExceptionOnErrorStatus() {
        restTemplate.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) { return false; }
        });
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    /** Creates a CONFIRMED order and returns its UUID. */
    private String createConfirmedOrder() {
        // Create
        ResponseEntity<OrderResponse> created = restTemplate.exchange(
                url("/api/v1/orders"), HttpMethod.POST,
                request(new CreateOrderRequest(CUSTOMER_A)), OrderResponse.class);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String orderId = created.getBody().id();

        // Add item
        restTemplate.exchange(
                url("/api/v1/orders/" + orderId + "/items"), HttpMethod.POST,
                request(new AddItemRequest(PRODUCT_A, "Test Product", 2)), OrderResponse.class);

        // Confirm
        restTemplate.exchange(
                url("/api/v1/orders/" + orderId + "/confirm"), HttpMethod.POST,
                new HttpEntity<>(headersWithIdemKey(UUID.randomUUID().toString())),
                OrderResponse.class);

        return orderId;
    }

    /** POST /api/v1/payments with a fresh idempotency key. */
    private ResponseEntity<PaymentResponse> initiatePayment(String orderId, String idemKey) {
        return restTemplate.exchange(
                url("/api/v1/payments"), HttpMethod.POST,
                new HttpEntity<>(new InitiatePaymentRequest(orderId), headersWithIdemKey(idemKey)),
                PaymentResponse.class);
    }

    /** POST /api/v1/payments/{id}/callback. */
    private ResponseEntity<Void> sendCallback(String paymentId,
                                               String gwPaymentId,
                                               String status,
                                               String idemKey) {
        return restTemplate.exchange(
                url("/api/v1/payments/" + paymentId + "/callback"), HttpMethod.POST,
                new HttpEntity<>(new PaymentCallbackRequest(gwPaymentId, status),
                        headersWithIdemKey(idemKey)), Void.class);
    }

    /** GET /api/v1/orders/{id} → OrderResponse. */
    private OrderResponse getOrder(String orderId) {
        return restTemplate.exchange(
                url("/api/v1/orders/" + orderId), HttpMethod.GET,
                request(), OrderResponse.class).getBody();
    }

    /** GET /api/v1/payments/{id} → PaymentResponse. */
    private ResponseEntity<PaymentResponse> getPayment(String paymentId) {
        return restTemplate.exchange(
                url("/api/v1/payments/" + paymentId), HttpMethod.GET,
                request(), PaymentResponse.class);
    }

    /** Error-path exchange — returns raw String body. */
    private ResponseEntity<String> exchangeStr(String path, HttpMethod method,
                                                Object body, String idemKey) {
        HttpHeaders h = idemKey != null ? headersWithIdemKey(idemKey) : authHeaders();
        return restTemplate.exchange(url(path), method,
                body == null ? new HttpEntity<>(h) : new HttpEntity<>(body, h), String.class);
    }

    private HttpHeaders headersWithIdemKey(String key) {
        HttpHeaders h = authHeaders();
        h.set("Idempotency-Key", key);
        return h;
    }

    /**
     * Inserts a PAYMENT_PENDING order + PENDING payment directly into the DB
     * to test the callback endpoint (InitiatePaymentService always resolves synchronously,
     * so PENDING payments never exist after the normal initiation flow).
     *
     * @return the payment UUID string
     */
    private String insertPaymentPendingState(String customerId) {
        String orderId   = UUID.randomUUID().toString();
        String paymentId = UUID.randomUUID().toString();
        Instant now      = Instant.now();

        Timestamp nowTs = Timestamp.from(now);

        jdbc.update(
                "INSERT INTO orders (id, customer_id, status, payment_attempts, " +
                "created_at, updated_at, version) " +
                "VALUES (CAST(? AS UUID), CAST(? AS UUID), 'PAYMENT_PENDING', 0, ?, ?, 0)",
                orderId, customerId, nowTs, nowTs);

        jdbc.update(
                "INSERT INTO order_items (id, order_id, product_id, product_name, " +
                "quantity, unit_price_amount, unit_price_currency) " +
                "VALUES (gen_random_uuid(), CAST(? AS UUID), 'PROD-CB', 'Callback Product', " +
                "2, 20.00, 'BRL')",
                orderId);

        jdbc.update(
                "INSERT INTO payments (id, order_id, amount, currency, status, " +
                "created_at, updated_at, version) " +
                "VALUES (CAST(? AS UUID), CAST(? AS UUID), 40.00, 'BRL', 'PENDING', ?, ?, 0)",
                paymentId, orderId, nowTs, nowTs);

        return paymentId;
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Initiate payment — happy path (gateway APPROVED)
    // ═══════════════════════════════════════════════════════════════════════════

    @Nested
    class InitiatePaymentApproved {

        @Test
        void should_return_201_with_location_header_when_approved() {
            String orderId = createConfirmedOrder();

            ResponseEntity<PaymentResponse> resp =
                    initiatePayment(orderId, UUID.randomUUID().toString());

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
            assertThat(resp.getHeaders().getLocation()).isNotNull();
            assertThat(resp.getHeaders().getLocation().toString())
                    .contains("/api/v1/payments/");
        }

        @Test
        void should_return_approved_payment_on_approved_gateway_response() {
            String orderId = createConfirmedOrder();

            PaymentResponse payment =
                    initiatePayment(orderId, UUID.randomUUID().toString()).getBody();

            assertThat(payment.status()).isEqualTo("APPROVED");
            assertThat(payment.orderId()).isEqualTo(orderId);
            assertThat(payment.gatewayPaymentId()).isNotBlank();
        }

        @Test
        void should_mark_order_as_paid_when_gateway_approves() {
            String orderId = createConfirmedOrder();
            initiatePayment(orderId, UUID.randomUUID().toString());

            assertThat(getOrder(orderId).status()).isEqualTo("PAID");
        }

        @Test
        void should_return_amount_matching_order_total() {
            // Default stub: product @ BRL 99.90, qty = 2 → total BRL 199.80
            String orderId = createConfirmedOrder();

            PaymentResponse payment =
                    initiatePayment(orderId, UUID.randomUUID().toString()).getBody();

            assertThat(payment.amount().amount()).isEqualByComparingTo("199.80");
            assertThat(payment.amount().currency()).isEqualTo("BRL");
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Initiate payment — single rejection
    // ═══════════════════════════════════════════════════════════════════════════

    @Nested
    class InitiatePaymentRejected {

        @Test
        void should_return_rejected_payment_on_rejected_gateway_response() {
            stubPaymentRejected();
            String orderId = createConfirmedOrder();

            PaymentResponse payment =
                    initiatePayment(orderId, UUID.randomUUID().toString()).getBody();

            assertThat(payment.status()).isEqualTo("REJECTED");
        }

        @Test
        void should_return_order_to_confirmed_with_incremented_attempt_count() {
            stubPaymentRejected();
            String orderId = createConfirmedOrder();
            initiatePayment(orderId, UUID.randomUUID().toString());

            OrderResponse order = getOrder(orderId);
            assertThat(order.status()).isEqualTo("CONFIRMED");
            assertThat(order.paymentAttempts()).isEqualTo(1);
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Initiate payment — 3 rejections → auto-cancel
    // ═══════════════════════════════════════════════════════════════════════════

    @Nested
    class ThreeRejections {

        @Test
        void should_cancel_order_after_third_payment_rejection() {
            stubPaymentRejected();
            String orderId = createConfirmedOrder();

            // Three independent payment attempts (each with a unique idempotency key)
            initiatePayment(orderId, UUID.randomUUID().toString()); // attempt 1 → CONFIRMED, attempts=1
            initiatePayment(orderId, UUID.randomUUID().toString()); // attempt 2 → CONFIRMED, attempts=2
            initiatePayment(orderId, UUID.randomUUID().toString()); // attempt 3 → CANCELLED

            OrderResponse order = getOrder(orderId);
            assertThat(order.status()).isEqualTo("CANCELLED");
            assertThat(order.paymentAttempts()).isEqualTo(3);
        }

        @Test
        void should_reject_all_three_payments_as_rejected() {
            stubPaymentRejected();
            String orderId = createConfirmedOrder();

            PaymentResponse p1 = initiatePayment(orderId, UUID.randomUUID().toString()).getBody();
            PaymentResponse p2 = initiatePayment(orderId, UUID.randomUUID().toString()).getBody();
            PaymentResponse p3 = initiatePayment(orderId, UUID.randomUUID().toString()).getBody();

            assertThat(p1.status()).isEqualTo("REJECTED");
            assertThat(p2.status()).isEqualTo("REJECTED");
            assertThat(p3.status()).isEqualTo("REJECTED");
        }

        @Test
        void should_return_409_when_attempting_payment_on_cancelled_order() {
            stubPaymentRejected();
            String orderId = createConfirmedOrder();

            initiatePayment(orderId, UUID.randomUUID().toString());
            initiatePayment(orderId, UUID.randomUUID().toString());
            initiatePayment(orderId, UUID.randomUUID().toString()); // auto-cancels

            // 4th attempt on CANCELLED order
            ResponseEntity<String> resp = exchangeStr(
                    "/api/v1/payments", HttpMethod.POST,
                    new InitiatePaymentRequest(orderId), UUID.randomUUID().toString());

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Initiate payment — idempotency
    // ═══════════════════════════════════════════════════════════════════════════

    @Nested
    class InitiatePaymentIdempotency {

        @Test
        void should_return_same_payment_on_duplicate_initiation_request() {
            String orderId = createConfirmedOrder();
            String idemKey = UUID.randomUUID().toString();

            PaymentResponse first  = initiatePayment(orderId, idemKey).getBody();
            PaymentResponse second = initiatePayment(orderId, idemKey).getBody();

            assertThat(first.id()).isEqualTo(second.id());
            assertThat(first.status()).isEqualTo(second.status());
        }

        @Test
        void should_call_gateway_exactly_once_on_duplicate_initiation() {
            String orderId = createConfirmedOrder();
            String idemKey = UUID.randomUUID().toString();

            initiatePayment(orderId, idemKey);
            initiatePayment(orderId, idemKey); // duplicate

            // Gateway should have been called only once
            wireMock.verify(1, postRequestedFor(urlPathEqualTo("/payments")));
        }

        @Test
        void should_return_201_on_both_duplicate_initiation_calls() {
            String orderId = createConfirmedOrder();
            String idemKey = UUID.randomUUID().toString();

            assertThat(initiatePayment(orderId, idemKey).getStatusCode())
                    .isEqualTo(HttpStatus.CREATED);
            assertThat(initiatePayment(orderId, idemKey).getStatusCode())
                    .isEqualTo(HttpStatus.CREATED);
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Initiate payment — error paths
    // ═══════════════════════════════════════════════════════════════════════════

    @Nested
    class InitiatePaymentErrors {

        @Test
        void should_return_404_when_order_not_found() {
            ResponseEntity<String> resp = exchangeStr(
                    "/api/v1/payments", HttpMethod.POST,
                    new InitiatePaymentRequest(UUID.randomUUID().toString()),
                    UUID.randomUUID().toString());

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        }

        @Test
        void should_return_409_when_order_is_not_confirmed() {
            // PENDING order cannot go directly to PAYMENT_PENDING
            ResponseEntity<OrderResponse> created = restTemplate.exchange(
                    url("/api/v1/orders"), HttpMethod.POST,
                    request(new CreateOrderRequest(CUSTOMER_A)), OrderResponse.class);
            String pendingOrderId = created.getBody().id();

            ResponseEntity<String> resp = exchangeStr(
                    "/api/v1/payments", HttpMethod.POST,
                    new InitiatePaymentRequest(pendingOrderId),
                    UUID.randomUUID().toString());

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        }

        @Test
        void should_return_400_when_idempotency_key_header_is_absent() {
            String orderId = createConfirmedOrder();

            ResponseEntity<String> resp = restTemplate.exchange(
                    url("/api/v1/payments"), HttpMethod.POST,
                    request(new InitiatePaymentRequest(orderId)), String.class);

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        }

        @Test
        void should_return_502_when_gateway_returns_5xx() {
            stubPaymentGatewayServerError();
            String orderId = createConfirmedOrder();

            ResponseEntity<String> resp = exchangeStr(
                    "/api/v1/payments", HttpMethod.POST,
                    new InitiatePaymentRequest(orderId), UUID.randomUUID().toString());

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Get payment
    // ═══════════════════════════════════════════════════════════════════════════

    @Nested
    class GetPayment {

        @Test
        void should_return_payment_by_id() {
            String orderId   = createConfirmedOrder();
            String paymentId = initiatePayment(orderId, UUID.randomUUID().toString())
                    .getBody().id();

            ResponseEntity<PaymentResponse> resp = getPayment(paymentId);

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(resp.getBody().id()).isEqualTo(paymentId);
            assertThat(resp.getBody().orderId()).isEqualTo(orderId);
        }

        @Test
        void should_return_404_when_payment_not_found() {
            ResponseEntity<String> resp = restTemplate.exchange(
                    url("/api/v1/payments/" + UUID.randomUUID()), HttpMethod.GET,
                    request(), String.class);

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Payment callback (async path — PENDING payment inserted via JDBC)
    // ═══════════════════════════════════════════════════════════════════════════

    @Nested
    class PaymentCallback {

        @Test
        void should_process_approved_callback_and_return_204() {
            String paymentId = insertPaymentPendingState(CUSTOMER_A);

            ResponseEntity<Void> resp = sendCallback(
                    paymentId, "GW-APPROVED-CB", "APPROVED", UUID.randomUUID().toString());

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        }

        @Test
        void should_approve_payment_and_mark_order_paid_via_callback() {
            String paymentId = insertPaymentPendingState(CUSTOMER_A);
            String orderId   = jdbc.queryForObject(
                    "SELECT order_id::text FROM payments WHERE id = ?::uuid", String.class, paymentId);

            sendCallback(paymentId, "GW-CB-APPROVED", "APPROVED", UUID.randomUUID().toString());

            PaymentResponse payment = getPayment(paymentId).getBody();
            assertThat(payment.status()).isEqualTo("APPROVED");
            assertThat(payment.gatewayPaymentId()).isEqualTo("GW-CB-APPROVED");

            assertThat(getOrder(orderId).status()).isEqualTo("PAID");
        }

        @Test
        void should_process_rejected_callback_and_return_204() {
            String paymentId = insertPaymentPendingState(CUSTOMER_A);

            ResponseEntity<Void> resp = sendCallback(
                    paymentId, "GW-REJECTED-CB", "REJECTED", UUID.randomUUID().toString());

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        }

        @Test
        void should_reject_payment_and_return_order_to_confirmed_via_callback() {
            String paymentId = insertPaymentPendingState(CUSTOMER_A);
            String orderId   = jdbc.queryForObject(
                    "SELECT order_id::text FROM payments WHERE id = ?::uuid", String.class, paymentId);

            sendCallback(paymentId, "GW-CB-REJECTED", "REJECTED", UUID.randomUUID().toString());

            assertThat(getPayment(paymentId).getBody().status()).isEqualTo("REJECTED");
            assertThat(getOrder(orderId).status()).isEqualTo("CONFIRMED");
        }

        @Test
        void should_return_204_on_duplicate_callback_with_same_idempotency_key() {
            String paymentId = insertPaymentPendingState(CUSTOMER_A);
            String idemKey   = UUID.randomUUID().toString();

            // First call processes the callback
            ResponseEntity<Void> first = sendCallback(
                    paymentId, "GW-CB-OK", "APPROVED", idemKey);
            assertThat(first.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

            // Second call with same key → early return (idempotent)
            ResponseEntity<Void> second = sendCallback(
                    paymentId, "GW-CB-OK", "APPROVED", idemKey);
            assertThat(second.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        }

        @Test
        void should_return_404_when_payment_not_found_for_callback() {
            ResponseEntity<String> resp = exchangeStr(
                    "/api/v1/payments/" + UUID.randomUUID() + "/callback",
                    HttpMethod.POST,
                    new PaymentCallbackRequest("GW-CB-X", "APPROVED"),
                    UUID.randomUUID().toString());

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        }

        @Test
        void should_return_400_when_callback_status_is_invalid() {
            String paymentId = insertPaymentPendingState(CUSTOMER_A);

            ResponseEntity<String> resp = exchangeStr(
                    "/api/v1/payments/" + paymentId + "/callback",
                    HttpMethod.POST,
                    new PaymentCallbackRequest("GW-CB-BAD", "PENDING"),
                    UUID.randomUUID().toString());

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        }

        @Test
        void should_return_400_when_idempotency_key_header_is_absent_for_callback() {
            String paymentId = insertPaymentPendingState(CUSTOMER_A);

            ResponseEntity<String> resp = restTemplate.exchange(
                    url("/api/v1/payments/" + paymentId + "/callback"), HttpMethod.POST,
                    request(new PaymentCallbackRequest("GW-X", "APPROVED")), String.class);

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Full end-to-end flow
    // ═══════════════════════════════════════════════════════════════════════════

    @Nested
    class FullEndToEndFlow {

        @Test
        void should_complete_full_order_and_payment_lifecycle_via_sync_gateway() {
            // 1. Create + add item + confirm
            String orderId = createConfirmedOrder();
            assertThat(getOrder(orderId).status()).isEqualTo("CONFIRMED");

            // 2. Initiate payment → gateway APPROVED (default stub)
            PaymentResponse payment =
                    initiatePayment(orderId, UUID.randomUUID().toString()).getBody();
            assertThat(payment.status()).isEqualTo("APPROVED");

            // 3. Order must be PAID
            assertThat(getOrder(orderId).status()).isEqualTo("PAID");

            // 4. Payment retrievable by ID
            assertThat(getPayment(payment.id()).getBody().status()).isEqualTo("APPROVED");
        }
    }
}
