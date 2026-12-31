package com.commercehub.payment.entity;

import java.time.Instant;
import java.util.UUID;

public record Payment(UUID orderId, String issuer, String subject, long amount, String currency, Instant holdUntil,
                      PaymentState state, String linkId, String checkoutUrl, String chargeId, String refundId) {
    public Payment link(PaymentState next, String link, String url, String charge) {
        return new Payment(orderId, issuer, subject, amount, currency, holdUntil, next, link, url, charge, refundId);
    }

    public Payment transition(PaymentState next) {
        return link(next, linkId, checkoutUrl, chargeId);
    }

    public Payment refund(PaymentState next, String refund) {
        return new Payment(orderId, issuer, subject, amount, currency, holdUntil, next, linkId, checkoutUrl, chargeId, refund);
    }
}
