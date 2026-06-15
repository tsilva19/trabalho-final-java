package br.com.marketplace.orderservice.infrastructure.adapter.out.http;

import br.com.marketplace.orderservice.domain.model.vo.CustomerId;
import br.com.marketplace.orderservice.domain.model.vo.OrderId;
import br.com.marketplace.orderservice.domain.port.out.NotificationServicePort;
import br.com.marketplace.orderservice.infrastructure.adapter.out.http.dto.NotificationRequest;
import io.github.resilience4j.bulkhead.annotation.Bulkhead;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;

/**
 * Fire-and-forget notification adapter.
 *
 * Failures are swallowed in the fallback methods so they never propagate back to
 * the business transaction. Circuit breaker protects the downstream service from
 * a flood of calls when the notification service is down.
 */
@Component
class NotificationServiceAdapter implements NotificationServicePort {

    private static final Logger log = LoggerFactory.getLogger(NotificationServiceAdapter.class);

    private final WebClient webClient;

    NotificationServiceAdapter(WebClient wiremockWebClient) {
        this.webClient = wiremockWebClient;
    }

    @Override
    @CircuitBreaker(name = "notification-service", fallbackMethod = "notifyOrderPaidFallback")
    @Bulkhead(name = "notification-service")
    public void notifyOrderPaid(CustomerId customerId, OrderId orderId) {
        post(new NotificationRequest("ORDER_PAID",
                customerId.value().toString(),
                orderId.value().toString()));
    }

    @Override
    @CircuitBreaker(name = "notification-service", fallbackMethod = "notifyOrderCancelledFallback")
    @Bulkhead(name = "notification-service")
    public void notifyOrderCancelled(CustomerId customerId, OrderId orderId) {
        post(new NotificationRequest("ORDER_CANCELLED",
                customerId.value().toString(),
                orderId.value().toString()));
    }

    private void post(NotificationRequest request) {
        webClient.post()
                .uri("/notifications")
                .bodyValue(request)
                .retrieve()
                .bodyToMono(Void.class)
                .timeout(Duration.ofSeconds(3))
                .block();
    }

    // ── Fallbacks (fire-and-forget: log and continue) ─────────────────────────

    @SuppressWarnings("unused")
    private void notifyOrderPaidFallback(CustomerId customerId, OrderId orderId, Throwable cause) {
        log.warn("ORDER_PAID notification skipped for order {} ({}): {}",
                orderId, cause.getClass().getSimpleName(), cause.getMessage());
    }

    @SuppressWarnings("unused")
    private void notifyOrderCancelledFallback(CustomerId customerId, OrderId orderId, Throwable cause) {
        log.warn("ORDER_CANCELLED notification skipped for order {} ({}): {}",
                orderId, cause.getClass().getSimpleName(), cause.getMessage());
    }
}
