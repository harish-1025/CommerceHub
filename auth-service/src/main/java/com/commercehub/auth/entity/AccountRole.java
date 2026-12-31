package com.commercehub.auth.entity;

import java.util.Set;

public enum AccountRole {
    CUSTOMER("users.self", "cart.self"),
    SELLER("users.self", "cart.self", "seller.profile", "catalog.write"),
    STAFF("users.self", "cart.self", "users.admin", "catalog.categories.write", "inventory.adjust");

    private final Set<String> scopes;

    AccountRole(String... scopes) {
        this.scopes = Set.of(scopes);
    }

    public boolean permits(Set<String> requestedScopes) {
        return scopes.containsAll(requestedScopes);
    }
}
