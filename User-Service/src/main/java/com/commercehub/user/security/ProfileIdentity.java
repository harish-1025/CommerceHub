package com.commercehub.user.security;

import org.springframework.security.oauth2.jwt.Jwt;

public record ProfileIdentity(String issuer, String subject) {
    public static ProfileIdentity from(Jwt jwt) {
        return new ProfileIdentity(jwt.getClaimAsString("iss"), jwt.getSubject());
    }
}
