package br.com.marketplace.orderservice.domain.port.out;

import br.com.marketplace.orderservice.domain.model.vo.Money;

/**
 * Anti-Corruption Layer toward the Catalog bounded context.
 *
 * Implementations call {@code GET /products/{id}} on WireMock (or the real
 * catalog-service) and translate the HTTP response into domain types:
 *
 * <ul>
 *   <li>HTTP 200 + status AVAILABLE → returns {@link ProductDetails}</li>
 *   <li>HTTP 422                     → throws a ProductUnavailableException</li>
 *   <li>HTTP 404                     → throws a ProductNotFoundException</li>
 *   <li>HTTP 5xx / timeout           → propagated as runtime; Resilience4j CB wraps the adapter</li>
 * </ul>
 *
 * Called once per item during {@code ConfirmOrderUseCase} to snapshot prices (ADR-002).
 */
public interface CatalogServicePort {

    /** Immutable snapshot of the product data needed at order-confirmation time. */
    record ProductDetails(String id, String name, Money price) {}

    /**
     * Fetches current product details.
     * Throws a domain or runtime exception when the product is unavailable or missing.
     */
    ProductDetails getProduct(String productId);
}
