package br.com.marketplace.orderservice.domain.port.in;

import br.com.marketplace.orderservice.domain.model.Payment;
import br.com.marketplace.orderservice.domain.model.vo.PaymentId;

/**
 * Retrieves a single payment by its identifier.
 *
 * Throws {@link br.com.marketplace.orderservice.domain.exception.PaymentNotFoundException}
 * when no payment exists for the given id.
 */
public interface GetPaymentUseCase {

    Payment getPayment(PaymentId paymentId);
}
