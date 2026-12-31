package com.commercehub.payment.gateway;

import com.commercehub.payment.entity.Payment;

public interface PaymentGateway {
    Payment reconcileLink(Payment payment);
    Payment reconcileRefund(Payment payment);
}
