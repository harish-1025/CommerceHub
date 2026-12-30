package com.commercehub.inventory.security;

import org.springframework.security.oauth2.jwt.Jwt;

public record Actor(String issuer, String subject) {
    public static Actor from(Jwt token) {
        return new Actor(token.getClaimAsString("iss"), token.getSubject());
    }

    public static Actor expiryWorker() {
        return new Actor("commercehub:inventory", "expiry-worker");
    }
}
