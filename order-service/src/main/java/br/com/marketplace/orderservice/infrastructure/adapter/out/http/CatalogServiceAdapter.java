package br.com.marketplace.orderservice.infrastructure.adapter.out.http;

import br.com.marketplace.orderservice.domain.exception.ProductNotFoundException;
import br.com.marketplace.orderservice.domain.exception.ProductUnavailableException;
import br.com.marketplace.orderservice.domain.model.vo.Money;
import br.com.marketplace.orderservice.domain.port.out.CatalogServicePort;
import br.com.marketplace.orderservice.infrastructure.adapter.out.http.dto.ProductResponse;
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
class CatalogServiceAdapter implements CatalogServicePort {

    private static final Logger log = LoggerFactory.getLogger(CatalogServiceAdapter.class);

    private final WebClient webClient;

    CatalogServiceAdapter(WebClient wiremockWebClient) {
        this.webClient = wiremockWebClient;
    }

    @Override
    @CircuitBreaker(name = "catalog-service")
    @Retry(name = "catalog-service")
    @Bulkhead(name = "catalog-service")
    public ProductDetails getProduct(String productId) {
        log.debug("Fetching product {}", productId);

        ProductResponse response = webClient.get()
                .uri("/products/{id}", productId)
                .retrieve()
                .onStatus(
                        status -> status.value() == 404,
                        res -> Mono.error(new ProductNotFoundException(productId)))
                .onStatus(
                        status -> status.value() == 422,
                        res -> Mono.error(new ProductUnavailableException(productId)))
                .onStatus(
                        HttpStatusCode::is5xxServerError,
                        res -> res.bodyToMono(String.class)
                                .defaultIfEmpty("<empty>")
                                .flatMap(body -> Mono.error(
                                        new RuntimeException("Catalog service 5xx: " + body))))
                .bodyToMono(ProductResponse.class)
                .timeout(Duration.ofSeconds(5))
                .block();

        if (response == null) {
            throw new ProductNotFoundException(productId);
        }
        if ("UNAVAILABLE".equals(response.status())) {
            throw new ProductUnavailableException(productId);
        }

        return new ProductDetails(
                response.id(),
                response.name(),
                Money.of(response.price().amount(), response.price().currency())
        );
    }
}
