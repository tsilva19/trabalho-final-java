package br.com.marketplace.orderservice.domain.port.out;

import br.com.marketplace.orderservice.domain.model.PaymentStatus;
import br.com.marketplace.orderservice.domain.model.vo.Money;
import br.com.marketplace.orderservice.domain.model.vo.OrderId;

/**
 * Anti-Corruption Layer toward the external Payment Gateway.
 *
 * Implementations call {@code POST /payments} on WireMock (or the real gateway)
 * and translate the HTTP response:
 *
 * <ul>
 *   <li>HTTP 200 + APPROVED / REJECTED → returns {@link Response}</li>
 *   <li>HTTP 503 / timeout             → propagated as runtime; Resilience4j CB wraps the adapter</li>
 * </ul>
 *
 * The gateway is Customer/Supplier: we own the callback contract
 * ({@code POST /api/v1/payments/{paymentId}/callback}) that the gateway must call.
 */
public interface PaymentGatewayPort {

    /**
     * The synchronous gateway response.
     * Note: real-world gateways often respond with PENDING here and deliver the
     * final status via the async callback; this model simplifies both paths into one.
     */
    record Response(String gatewayPaymentId, PaymentStatus status) {}

    /**
     * Submits a payment request to the gateway.
     *
     * @param orderId the order being paid
     * @param amount  total amount to charge
     * @return gateway response with a correlation id and initial status
     */
    Response requestPayment(OrderId orderId, Money amount);
}
