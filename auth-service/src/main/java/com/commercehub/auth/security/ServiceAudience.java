package com.commercehub.auth.security;

import java.util.Arrays;
import java.util.Set;

public enum ServiceAudience {
    AUTH("auth-service", Set.of()),
    USER("user-service", Set.of("users.self", "seller.profile", "users.admin")),
    PRODUCT("product-service", Set.of("catalog.write", "catalog.categories.write")),
    INVENTORY("inventory-service", Set.of("inventory.adjust")),
    CART("cart-service", Set.of("cart.self")),
    ORDER("order-service", Set.of("orders.self")),
    PAYMENT("payment-service", Set.of("payments.self"));

    public static final String NOTIFICATION_CLIENT = "commercehub-notification";
    public static final String RECIPIENT_SCOPE = "accounts.notification-recipient";
    public static final String PAYMENT_ORDER = "commercehub-payment-order";
    public static final String CART_READER = "commercehub-order-cart";
    public static final String ORDER_CLIENT = "commercehub-order";
    public static final String RESERVATION_SCOPE = "inventory.reserve";

    private final String audience;
    private final Set<String> interactiveScopes;

    ServiceAudience(String audience, Set<String> interactiveScopes) {
        this.audience = audience;
        this.interactiveScopes = interactiveScopes;
    }

    public String audience() {
        return audience;
    }

    public String webClientId() {
        return "commercehub-web-" + audience;
    }

    public Set<String> interactiveScopes() {
        return interactiveScopes;
    }

    public static ServiceAudience forClient(String clientId) {
        if (NOTIFICATION_CLIENT.equals(clientId)) return AUTH;
        if (PAYMENT_ORDER.equals(clientId)) return ORDER;
        if (CART_READER.equals(clientId)) {
            return CART;
        }
        if (ORDER_CLIENT.equals(clientId)) {
            return INVENTORY;
        }
        return Arrays.stream(values())
                .filter(service -> service.webClientId().equals(clientId))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown registered client"));
    }
}
