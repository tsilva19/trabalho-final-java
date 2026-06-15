package br.com.marketplace.orderservice.domain.exception;

/**
 * Thrown when the Catalog Service responds with HTTP 404 for a given product id.
 * Interrupts the order confirmation flow.
 * Maps to HTTP 404 in the GlobalExceptionHandler.
 */
public class ProductNotFoundException extends RuntimeException {

    private final String productId;

    public ProductNotFoundException(String productId) {
        super("Product not found in catalog: " + productId);
        this.productId = productId;
    }

    public String productId() {
        return productId;
    }
}
