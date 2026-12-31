package com.commercehub.payment.service;

import com.commercehub.payment.repository.PaymentRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class PaymentRecovery {
    private final PaymentRepository payments;
    private final PaymentService service;
    public PaymentRecovery(PaymentRepository payments, PaymentService service) {
        this.payments = payments;
        this.service = service;
    }

    @Scheduled(fixedDelayString = "${payment.recovery-delay:3s}", initialDelayString = "${payment.recovery-delay:3s}")
    public void recover() {
        payments.due().forEach(service::advance);
    }
}
