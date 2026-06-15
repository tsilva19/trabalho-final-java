package br.com.marketplace.orderservice.infrastructure.adapter.out.http;

import br.com.marketplace.orderservice.domain.exception.PaymentGatewayException;
import br.com.marketplace.orderservice.domain.model.PaymentStatus;
import br.com.marketplace.orderservice.domain.model.vo.Money;
import br.com.marketplace.orderservice.domain.model.vo.OrderId;
import br.com.marketplace.orderservice.domain.port.out.PaymentGatewayPort;
import br.com.marketplace.orderservice.infrastructure.adapter.out.http.dto.PaymentGatewayRequest;
import br.com.marketplace.orderservice.infrastructure.adapter.out.http.dto.PaymentGatewayResponse;
import io.github.resilience4j.bulkhead.annotation.Bulkhead;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.Duration;

@Component
class PaymentGatewayAdapter implements PaymentGatewayPort {

    private static final Logger log = LoggerFactory.getLogger(PaymentGatewayAdapter.class);

    private final WebClient webClient;

    PaymentGatewayAdapter(WebClient wiremockWebClient) {
        this.webClient = wiremockWebClient;
    }

    /**
     * No {@code @Retry} here by design: retrying a payment submission can cause
     * double-charges if the first request reached the gateway but the response
     * timed out. Idempotency on the gateway side is the correct guard.
     */
    @Override
    @CircuitBreaker(name = "payment-gateway", fallbackMethod = "requestPaymentFallback")
    @Bulkhead(name = "payment-gateway")
    public Response requestPayment(OrderId orderId, Money amount) {
        log.debug("Requesting payment for order {}, amount {}", orderId, amount);

        PaymentGatewayRequest request = new PaymentGatewayRequest(
                orderId.value().toString(),
                amount.amount(),
                amount.currency()
        );

        PaymentGatewayResponse response = webClient.post()
                .uri("/payments")
                .bodyValue(request)
                .retrieve()
                .onStatus(
                        HttpStatusCode::is4xxClientError,
                        res -> res.bodyToMono(String.class)
                                .defaultIfEmpty("<empty>")
                                .flatMap(body -> Mono.error(
                                        new PaymentGatewayException("Gateway rejected request (4xx): " + body))))
                .onStatus(
                        HttpStatusCode::is5xxServerError,
                        res -> res.bodyToMono(String.class)
                                .defaultIfEmpty("<empty>")
                                .flatMap(body -> Mono.error(
                                        new PaymentGatewayException("Gateway error (5xx): " + body))))
                .bodyToMono(PaymentGatewayResponse.class)
                .timeout(Duration.ofSeconds(10))
                .block();

        if (response == null || response.gatewayPaymentId() == null) {
            throw new PaymentGatewayException("Gateway returned an empty or invalid response");
        }

        PaymentStatus status;
        try {
            status = PaymentStatus.valueOf(response.status());
        } catch (IllegalArgumentException e) {
            throw new PaymentGatewayException("Unknown gateway status: " + response.status());
        }

        return new Response(response.gatewayPaymentId(), status);
    }

    private Response requestPaymentFallback(OrderId orderId, Money amount, Throwable cause) {
        log.error("Payment gateway circuit open for order {}: {}", orderId, cause.getMessage());
        throw new PaymentGatewayException("Payment gateway unavailable (circuit open)", cause);
    }
}
