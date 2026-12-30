package com.commercehub.inventory.exception;

public class CatalogUnavailable extends RuntimeException {
    public CatalogUnavailable(Throwable cause) {
        super("Product Service unavailable", cause);
    }
}
