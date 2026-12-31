package com.commercehub.payment.dto;

import java.time.Instant;
import java.util.UUID;
import com.commercehub.payment.entity.Payment;
import com.commercehub.payment.entity.PaymentState;

public record PaymentView(UUID orderId, PaymentState state, long amountMinor, String currency,
                          Instant reservationExpiresAt, String checkoutUrl) {
    public static PaymentView from(Payment payment) {
        boolean payable = payment.state() == PaymentState.OPEN && payment.holdUntil().isAfter(Instant.now());
        return new PaymentView(payment.orderId(), payment.state(), payment.amount(), payment.currency(),
                payment.holdUntil(), payable ? payment.checkoutUrl() : null);
    }
}
