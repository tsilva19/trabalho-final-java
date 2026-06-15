package br.com.marketplace.orderservice.infrastructure.adapter.out.http;

import br.com.marketplace.orderservice.domain.exception.CustomerBlockedException;
import br.com.marketplace.orderservice.domain.exception.CustomerNotFoundException;
import br.com.marketplace.orderservice.domain.model.vo.CustomerId;
import br.com.marketplace.orderservice.domain.port.out.CustomerServicePort;
import br.com.marketplace.orderservice.infrastructure.adapter.out.http.dto.CustomerResponse;
import io.github.resilience4j.bulkhead.annotation.Bulkhead;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.Duration;

@Component
class CustomerServiceAdapter implements CustomerServicePort {

    private static final Logger log = LoggerFactory.getLogger(CustomerServiceAdapter.class);

    private final WebClient webClient;

    CustomerServiceAdapter(WebClient wiremockWebClient) {
        this.webClient = wiremockWebClient;
    }

    /**
     * Stacking order (outermost → innermost): Bulkhead → Retry → CircuitBreaker.
     * 4xx domain exceptions are listed in {@code resilience4j.circuitbreaker.instances
     * .customer-service.ignore-exceptions} and {@code retry.instances.customer-service
     * .ignore-exceptions} so they never count as infrastructure failures.
     */
    @Override
    @CircuitBreaker(name = "customer-service")
    @Retry(name = "customer-service")
    @Bulkhead(name = "customer-service")
    public void validateActive(CustomerId customerId) {
        log.debug("Validating customer {}", customerId);

        CustomerResponse response = webClient.get()
                .uri("/customers/{id}", customerId.value())
                .retrieve()
                .onStatus(
                        status -> status.value() == 404,
                        res -> Mono.error(new CustomerNotFoundException(customerId)))
                .onStatus(
                        HttpStatusCode::is5xxServerError,
                        res -> res.bodyToMono(String.class)
                                .defaultIfEmpty("<empty>")
                                .flatMap(body -> Mono.error(
                                        new RuntimeException("Customer service 5xx: " + body))))
                .bodyToMono(CustomerResponse.class)
                .timeout(Duration.ofSeconds(5))
                .block();

        if (response != null && "BLOCKED".equals(response.status())) {
            throw new CustomerBlockedException(customerId);
        }
    }
}
