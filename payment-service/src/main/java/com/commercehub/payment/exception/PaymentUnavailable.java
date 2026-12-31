package com.commercehub.payment.exception;

public class PaymentUnavailable extends RuntimeException {
    public PaymentUnavailable(String message) { super(message); }
    public PaymentUnavailable(String message, Throwable cause) { super(message, cause); }
}
