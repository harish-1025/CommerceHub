package com.commercehub.cart.exception;

public class ProductNotFoundException extends RuntimeException {
    public ProductNotFoundException() {
        super("Product is unavailable in the published catalog");
    }
}
