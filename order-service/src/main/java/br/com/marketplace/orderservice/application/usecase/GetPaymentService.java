package br.com.marketplace.orderservice.application.usecase;

import br.com.marketplace.orderservice.domain.exception.PaymentNotFoundException;
import br.com.marketplace.orderservice.domain.model.Payment;
import br.com.marketplace.orderservice.domain.model.vo.PaymentId;
import br.com.marketplace.orderservice.domain.port.in.GetPaymentUseCase;
import br.com.marketplace.orderservice.domain.port.out.PaymentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class GetPaymentService implements GetPaymentUseCase {

    private final PaymentRepository paymentRepository;

    GetPaymentService(PaymentRepository paymentRepository) {
        this.paymentRepository = paymentRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Payment getPayment(PaymentId paymentId) {
        return paymentRepository.findById(paymentId)
                .orElseThrow(() -> new PaymentNotFoundException(paymentId));
    }
}
