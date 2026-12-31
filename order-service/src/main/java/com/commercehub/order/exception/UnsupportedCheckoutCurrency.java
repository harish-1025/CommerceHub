package com.commercehub.order.exception;

public class UnsupportedCheckoutCurrency extends RuntimeException {
    public UnsupportedCheckoutCurrency(String currency) {
        super("Checkout currently supports INR and USD. The cart is priced in " + currency + ".");
    }
}
