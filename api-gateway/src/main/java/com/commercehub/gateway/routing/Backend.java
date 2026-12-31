package com.commercehub.gateway.routing;

public enum Backend {
    AUTH("auth-service"), USER("user-service"), PRODUCT("product-service"), INVENTORY("inventory-service"), CART("cart-service"), ORDER("order-service"), PAYMENT("payment-service");

    private final String serviceId;

    Backend(String serviceId) {
        this.serviceId = serviceId;
    }

    public String serviceId() {
        return serviceId;
    }
}
