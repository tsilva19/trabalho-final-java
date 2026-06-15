package br.com.marketplace.orderservice.infrastructure.adapter.in.web;

import br.com.marketplace.orderservice.domain.exception.CustomerBlockedException;
import br.com.marketplace.orderservice.domain.exception.CustomerNotFoundException;
import br.com.marketplace.orderservice.domain.exception.DuplicateActiveOrderException;
import br.com.marketplace.orderservice.domain.exception.InvalidOrderStateException;
import br.com.marketplace.orderservice.domain.exception.OrderConcurrentModificationException;
import br.com.marketplace.orderservice.domain.exception.OrderNotFoundException;
import br.com.marketplace.orderservice.domain.exception.PaymentGatewayException;
import br.com.marketplace.orderservice.domain.exception.PaymentNotFoundException;
import br.com.marketplace.orderservice.domain.exception.ProductNotFoundException;
import br.com.marketplace.orderservice.domain.exception.ProductUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.net.URI;
import java.util.List;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private static final String ERROR_BASE = "/errors/";

    // ── 404 Not Found ─────────────────────────────────────────────────────────

    @ExceptionHandler(OrderNotFoundException.class)
    public ProblemDetail handleOrderNotFound(OrderNotFoundException ex) {
        ProblemDetail problem = problem(HttpStatus.NOT_FOUND, "order-not-found", ex.getMessage());
        problem.setProperty("orderId", ex.orderId().value());
        return problem;
    }

    @ExceptionHandler(PaymentNotFoundException.class)
    public ProblemDetail handlePaymentNotFound(PaymentNotFoundException ex) {
        ProblemDetail problem = problem(HttpStatus.NOT_FOUND, "payment-not-found", ex.getMessage());
        problem.setProperty("paymentId", ex.paymentId().value());
        return problem;
    }

    @ExceptionHandler(CustomerNotFoundException.class)
    public ProblemDetail handleCustomerNotFound(CustomerNotFoundException ex) {
        ProblemDetail problem = problem(HttpStatus.NOT_FOUND, "customer-not-found", ex.getMessage());
        problem.setProperty("customerId", ex.customerId().value());
        return problem;
    }

    @ExceptionHandler(ProductNotFoundException.class)
    public ProblemDetail handleProductNotFound(ProductNotFoundException ex) {
        ProblemDetail problem = problem(HttpStatus.NOT_FOUND, "product-not-found", ex.getMessage());
        problem.setProperty("productId", ex.productId());
        return problem;
    }

    // ── 409 Conflict ──────────────────────────────────────────────────────────

    @ExceptionHandler(InvalidOrderStateException.class)
    public ProblemDetail handleInvalidOrderState(InvalidOrderStateException ex) {
        ProblemDetail problem = problem(HttpStatus.CONFLICT, "invalid-order-state", ex.getMessage());
        problem.setProperty("orderId", ex.orderId().value());
        return problem;
    }

    @ExceptionHandler(DuplicateActiveOrderException.class)
    public ProblemDetail handleDuplicateActiveOrder(DuplicateActiveOrderException ex) {
        ProblemDetail problem = problem(HttpStatus.CONFLICT, "duplicate-active-order", ex.getMessage());
        problem.setProperty("customerId", ex.customerId().value());
        return problem;
    }

    @ExceptionHandler(OrderConcurrentModificationException.class)
    public ProblemDetail handleConcurrentModification(OrderConcurrentModificationException ex) {
        log.warn("Optimistic lock conflict on order {}", ex.orderId(), ex);
        ProblemDetail problem = problem(HttpStatus.CONFLICT, "concurrent-modification", ex.getMessage());
        problem.setProperty("orderId", ex.orderId().value());
        return problem;
    }

    // ── 422 Unprocessable Entity ───────────────────────────────────────────────

    @ExceptionHandler(CustomerBlockedException.class)
    public ProblemDetail handleCustomerBlocked(CustomerBlockedException ex) {
        ProblemDetail problem = problem(HttpStatus.UNPROCESSABLE_ENTITY, "customer-blocked", ex.getMessage());
        problem.setProperty("customerId", ex.customerId().value());
        return problem;
    }

    @ExceptionHandler(ProductUnavailableException.class)
    public ProblemDetail handleProductUnavailable(ProductUnavailableException ex) {
        ProblemDetail problem = problem(HttpStatus.UNPROCESSABLE_ENTITY, "product-unavailable", ex.getMessage());
        problem.setProperty("productId", ex.productId());
        return problem;
    }

    // ── 400 Bad Request ───────────────────────────────────────────────────────

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleValidation(MethodArgumentNotValidException ex) {
        List<FieldViolation> violations = ex.getBindingResult().getAllErrors().stream()
                .filter(e -> e instanceof FieldError)
                .map(e -> (FieldError) e)
                .map(e -> new FieldViolation(e.getField(), e.getDefaultMessage()))
                .toList();

        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "validation-error",
                "Request body contains invalid fields");
        problem.setProperty("violations", violations);
        return problem;
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ProblemDetail handleMethodValidation(HandlerMethodValidationException ex) {
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "validation-error",
                "One or more request parameters are invalid");
        problem.setProperty("detail", ex.getMessage());
        return problem;
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ProblemDetail handleMissingHeader(MissingRequestHeaderException ex) {
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "missing-header",
                "Required header is absent: " + ex.getHeaderName());
        problem.setProperty("headerName", ex.getHeaderName());
        return problem;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail handleNotReadable(HttpMessageNotReadableException ex) {
        return problem(HttpStatus.BAD_REQUEST, "malformed-request", "Request body could not be parsed");
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ProblemDetail handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        String detail = String.format("Parameter '%s' must be a valid %s",
                ex.getName(), ex.getRequiredType() != null ? ex.getRequiredType().getSimpleName() : "value");
        return problem(HttpStatus.BAD_REQUEST, "invalid-parameter", detail);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleIllegalArgument(IllegalArgumentException ex) {
        return problem(HttpStatus.BAD_REQUEST, "invalid-argument", ex.getMessage());
    }

    // ── 502 Bad Gateway ───────────────────────────────────────────────────────

    @ExceptionHandler(PaymentGatewayException.class)
    public ProblemDetail handlePaymentGateway(PaymentGatewayException ex) {
        log.error("Payment gateway error", ex);
        return problem(HttpStatus.BAD_GATEWAY, "payment-gateway-error",
                "The payment gateway is temporarily unavailable. Please retry.");
    }

    // ── 500 Internal Server Error (fallback) ──────────────────────────────────

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpected(Exception ex) {
        log.error("Unexpected error", ex);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "internal-error",
                "An unexpected error occurred. Please contact support.");
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private ProblemDetail problem(HttpStatus status, String errorSlug, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create(ERROR_BASE + errorSlug));
        problem.setTitle(toTitle(errorSlug));
        return problem;
    }

    private String toTitle(String slug) {
        String[] parts = slug.split("-");
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(Character.toUpperCase(part.charAt(0)));
            sb.append(part.substring(1));
        }
        return sb.toString();
    }

    record FieldViolation(String field, String message) {}
}
