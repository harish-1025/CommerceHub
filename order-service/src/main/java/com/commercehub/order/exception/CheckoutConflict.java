package com.commercehub.order.exception;

public class CheckoutConflict extends RuntimeException {
    public CheckoutConflict(String message) {
        super(message);
    }
}
