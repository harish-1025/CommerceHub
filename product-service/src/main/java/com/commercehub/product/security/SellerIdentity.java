package com.commercehub.product.security;

import org.springframework.security.oauth2.jwt.Jwt;

public record SellerIdentity(String issuer, String subject) {
    public static SellerIdentity from(Jwt token) {
        return new SellerIdentity(token.getClaimAsString("iss"), token.getSubject());
    }
}
