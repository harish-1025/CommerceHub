package com.commercehub.auth.entity;

import java.util.Set;

public enum AccountRole {
    CUSTOMER("users.self", "cart.self", "orders.self"),
    SELLER("users.self", "cart.self", "orders.self", "seller.profile", "catalog.write"),
    STAFF("users.self", "cart.self", "orders.self", "users.admin", "catalog.categories.write", "inventory.adjust");

    private final Set<String> scopes;

    AccountRole(String... scopes) {
        this.scopes = Set.of(scopes);
    }

    public boolean permits(Set<String> requestedScopes) {
        return scopes.containsAll(requestedScopes);
    }
}
