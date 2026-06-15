package br.com.marketplace.orderservice;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.wiremock.spring.ConfigureWireMock;
import org.wiremock.spring.EnableWireMock;
import org.wiremock.spring.InjectWireMock;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * Base class for all integration tests.
 *
 * Provides:
 *  - PostgreSQL via Testcontainers (shared across the JVM process with reuse=true)
 *  - WireMock in-process server via wiremock-spring-boot
 *  - JWT mock that accepts any Bearer token with full scopes
 *  - Per-test database truncation
 *  - WireMock helper stubs for every external service scenario
 *  - Pre-configured RestTemplate with the Bearer token header
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@EnableWireMock(
        @ConfigureWireMock(name = "wiremock", baseUrlProperties = {"wiremock.base-url"})
)
abstract class IntegrationTestBase {

    // ── PostgreSQL ─────────────────────────────────────────────────────────────
    // Started once per JVM via static initializer; NOT managed by @Testcontainers
    // so the JUnit 5 extension never stops it between @Nested class boundaries or
    // Spring context reloads. The container outlives any single test class.
    static final PostgreSQLContainer<?> POSTGRES;

    static {
        POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
                .withDatabaseName("orderdb")
                .withUsername("order_user")
                .withPassword("secret");
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void configureContainerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",      POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);

        // A placeholder value is required so Spring Boot parses application.yml
        // without failing on the missing env-var. The actual JwtDecoder is replaced
        // by the @MockBean below, so this URI is never contacted at runtime.
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri",
                () -> "http://localhost/test-issuer");
    }

    // ── WireMock ───────────────────────────────────────────────────────────────

    @InjectWireMock("wiremock")
    protected WireMockServer wireMock;

    // ── JWT (replaces NimbusJwtDecoder; @ConditionalOnMissingBean backs off) ──

    @MockBean
    protected JwtDecoder jwtDecoder;

    // ── Spring beans ───────────────────────────────────────────────────────────

    @LocalServerPort
    protected int port;

    @Autowired
    protected JdbcTemplate jdbc;

    protected RestTemplate restTemplate;

    // ── Lifecycle ──────────────────────────────────────────────────────────────

    @BeforeEach
    void setUpBase() {
        restTemplate = new RestTemplate();

        // Accept any Bearer token; return a Jwt with all four business scopes.
        when(jwtDecoder.decode(anyString()))
                .thenAnswer(inv -> buildTestJwt(inv.getArgument(0)));

        // Reset all stubs and request history, then register safe defaults.
        wireMock.resetAll();
        stubDefaultCustomerActive();
        stubDefaultProductAvailable();
        stubDefaultPaymentApproved();
        stubDefaultNotificationSuccess();

        cleanDatabase();
    }

    // ── URL / header helpers ───────────────────────────────────────────────────

    protected String url(String path) {
        return "http://localhost:" + port + path;
    }

    protected HttpHeaders authHeaders() {
        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth("test-token");
        h.setContentType(MediaType.APPLICATION_JSON);
        return h;
    }

    protected <T> HttpEntity<T> request(T body) {
        return new HttpEntity<>(body, authHeaders());
    }

    protected HttpEntity<Void> request() {
        return new HttpEntity<>(authHeaders());
    }

    // ── JWT builder ────────────────────────────────────────────────────────────

    private Jwt buildTestJwt(String token) {
        return Jwt.withTokenValue(token)
                .header("alg", "none")
                .issuer("http://localhost/test-issuer")
                .subject("integration-test-user")
                .claim("scope", "orders:read orders:write payments:read payments:write")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plus(1, ChronoUnit.HOURS))
                .build();
    }

    // ── Customer Service stubs ─────────────────────────────────────────────────

    /** Stub a specific customer as ACTIVE (priority 1, overrides the catch-all). */
    protected void stubCustomerActive(String customerId) {
        wireMock.stubFor(get(urlPathEqualTo("/customers/" + customerId))
                .atPriority(1)
                .willReturn(okJson("""
                        {"id":"%s","name":"Test Customer",\
"email":"test@example.com","status":"ACTIVE"}
                        """.formatted(customerId))));
    }

    protected void stubCustomerBlocked(String customerId) {
        wireMock.stubFor(get(urlPathEqualTo("/customers/" + customerId))
                .atPriority(1)
                .willReturn(okJson("""
                        {"id":"%s","name":"Blocked Customer",\
"email":"blocked@example.com","status":"BLOCKED"}
                        """.formatted(customerId))));
    }

    protected void stubCustomerNotFound(String customerId) {
        wireMock.stubFor(get(urlPathEqualTo("/customers/" + customerId))
                .atPriority(1)
                .willReturn(notFound()
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":\"Customer not found\"}")));
    }

    protected void stubCustomerServerError(String customerId) {
        wireMock.stubFor(get(urlPathEqualTo("/customers/" + customerId))
                .atPriority(1)
                .willReturn(serverError()
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":\"Internal Server Error\"}")));
    }

    /** Catch-all: any customer UUID → ACTIVE. */
    private void stubDefaultCustomerActive() {
        wireMock.stubFor(get(urlPathMatching("/customers/.*"))
                .atPriority(10)
                .willReturn(okJson("""
                        {"id":"default-customer","name":"Default Customer",\
"email":"default@example.com","status":"ACTIVE"}
                        """)));
    }

    // ── Catalog Service stubs ─────────────────────────────────────────────────

    protected void stubProductAvailable(String productId, BigDecimal price) {
        wireMock.stubFor(get(urlPathEqualTo("/products/" + productId))
                .atPriority(1)
                .willReturn(okJson("""
                        {"id":"%s","name":"Test Product %s","status":"AVAILABLE",\
"price":{"amount":%s,"currency":"BRL"}}
                        """.formatted(productId, productId, price))));
    }

    protected void stubProductUnavailable(String productId) {
        wireMock.stubFor(get(urlPathEqualTo("/products/" + productId))
                .atPriority(1)
                .willReturn(okJson("""
                        {"id":"%s","name":"Unavailable Product","status":"UNAVAILABLE",\
"price":{"amount":0,"currency":"BRL"}}
                        """.formatted(productId))));
    }

    protected void stubProductUnavailable422(String productId) {
        wireMock.stubFor(get(urlPathEqualTo("/products/" + productId))
                .atPriority(1)
                .willReturn(aResponse()
                        .withStatus(422)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":\"Product not available for purchase\"}")));
    }

    protected void stubProductNotFound(String productId) {
        wireMock.stubFor(get(urlPathEqualTo("/products/" + productId))
                .atPriority(1)
                .willReturn(notFound()
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":\"Product not found\"}")));
    }

    protected void stubProductServerError(String productId) {
        wireMock.stubFor(get(urlPathEqualTo("/products/" + productId))
                .atPriority(1)
                .willReturn(serverError()
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":\"Catalog service unavailable\"}")));
    }

    /** Catch-all: any product → AVAILABLE at BRL 99.90. */
    private void stubDefaultProductAvailable() {
        wireMock.stubFor(get(urlPathMatching("/products/.*"))
                .atPriority(10)
                .willReturn(okJson("""
                        {"id":"DEFAULT-PROD","name":"Default Product","status":"AVAILABLE",\
"price":{"amount":99.90,"currency":"BRL"}}
                        """)));
    }

    // ── Payment Gateway stubs ─────────────────────────────────────────────────

    /** Override the default to force an APPROVED response (explicit priority 1). */
    protected void stubPaymentApproved() {
        wireMock.stubFor(post(urlPathEqualTo("/payments"))
                .atPriority(1)
                .willReturn(okJson("""
                        {"gatewayPaymentId":"GW-TEST-APPROVED","status":"APPROVED"}
                        """)));
    }

    protected void stubPaymentRejected() {
        wireMock.stubFor(post(urlPathEqualTo("/payments"))
                .atPriority(1)
                .willReturn(okJson("""
                        {"gatewayPaymentId":"GW-TEST-REJECTED","status":"REJECTED"}
                        """)));
    }

    protected void stubPaymentGatewayServerError() {
        wireMock.stubFor(post(urlPathEqualTo("/payments"))
                .atPriority(1)
                .willReturn(serverError()
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":\"Payment gateway unavailable\"}")));
    }

    protected void stubPaymentGatewayBadRequest() {
        wireMock.stubFor(post(urlPathEqualTo("/payments"))
                .atPriority(1)
                .willReturn(badRequest()
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":\"Invalid payment request\"}")));
    }

    /** Default (priority 10): any POST /payments → APPROVED. */
    private void stubDefaultPaymentApproved() {
        wireMock.stubFor(post(urlPathEqualTo("/payments"))
                .atPriority(10)
                .willReturn(okJson("""
                        {"gatewayPaymentId":"GW-DEFAULT","status":"APPROVED"}
                        """)));
    }

    // ── Notification Service stubs ────────────────────────────────────────────

    protected void stubNotificationServerError() {
        wireMock.stubFor(post(urlPathEqualTo("/notifications"))
                .atPriority(1)
                .willReturn(serverError()
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":\"Notification service unavailable\"}")));
    }

    /** Default: any POST /notifications → 204 No Content. */
    private void stubDefaultNotificationSuccess() {
        wireMock.stubFor(post(urlPathEqualTo("/notifications"))
                .atPriority(10)
                .willReturn(noContent()));
    }

    // ── Database cleanup ───────────────────────────────────────────────────────

    private void cleanDatabase() {
        // CASCADE handles FK constraints automatically.
        // Faster than DELETE because it skips row-by-row trigger evaluation.
        jdbc.execute("TRUNCATE TABLE idempotency_keys, payments, order_items, orders CASCADE");
    }
}
