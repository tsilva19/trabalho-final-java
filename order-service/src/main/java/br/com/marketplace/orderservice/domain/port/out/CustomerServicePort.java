package br.com.marketplace.orderservice.domain.port.out;

import br.com.marketplace.orderservice.domain.model.vo.CustomerId;

/**
 * Anti-Corruption Layer toward the Customer bounded context.
 *
 * Implementations call {@code GET /customers/{id}} on WireMock (or the real
 * customer-service) and translate the HTTP response into domain exceptions:
 *
 * <ul>
 *   <li>HTTP 200 + status ACTIVE  → returns normally</li>
 *   <li>HTTP 200 + status BLOCKED → throws {@link br.com.marketplace.orderservice.domain.exception.CustomerBlockedException}</li>
 *   <li>HTTP 404               → throws {@link br.com.marketplace.orderservice.domain.exception.OrderNotFoundException}
 *                                (or a CustomerNotFoundException if one is added)</li>
 *   <li>HTTP 5xx / timeout     → propagated as a runtime exception; Resilience4j
 *                                circuit breaker wraps the adapter</li>
 * </ul>
 */
public interface CustomerServicePort {

    /**
     * Validates that the customer exists and is ACTIVE.
     * Returns normally on success; throws a domain exception on failure.
     */
    void validateActive(CustomerId customerId);
}
