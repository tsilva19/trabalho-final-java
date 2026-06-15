package br.com.marketplace.orderservice.domain.exception;

/**
 * Thrown when the Catalog Service responds with HTTP 422 for a given product id,
 * indicating the product exists but is currently out of stock or unavailable.
 * Interrupts the order confirmation flow.
 * Maps to HTTP 422 in the GlobalExceptionHandler.
 */
public class ProductUnavailableException extends RuntimeException {

    private final String productId;

    public ProductUnavailableException(String productId) {
        super("Product is currently unavailable: " + productId);
        this.productId = productId;
    }

    public String productId() {
        return productId;
    }
}
