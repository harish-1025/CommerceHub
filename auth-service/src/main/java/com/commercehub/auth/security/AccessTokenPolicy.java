package com.commercehub.auth.security;

import java.util.Collections;
import java.util.HashSet;
import java.util.UUID;

import com.commercehub.auth.repository.AccountRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;
import org.springframework.stereotype.Component;

@Component
public class AccessTokenPolicy implements OAuth2TokenCustomizer<JwtEncodingContext> {

    private final AccountRepository accounts;

    public AccessTokenPolicy(AccountRepository accounts) {
        this.accounts = accounts;
    }

    @Override
    public void customize(JwtEncodingContext context) {
        if (!OAuth2TokenType.ACCESS_TOKEN.equals(context.getTokenType())) {
            return;
        }
        String clientId = context.getRegisteredClient().getClientId();
        if (!AuthorizationGrantType.CLIENT_CREDENTIALS.equals(context.getAuthorizationGrantType())) {
            var scopes = new HashSet<>(context.getAuthorizedScopes());
            scopes.remove(OidcScopes.OPENID);
            UUID accountId = UUID.fromString(context.getPrincipal().getName());
            boolean permitted = accounts.findRole(accountId).filter(role -> role.permits(scopes)).isPresent();
            if (!permitted) {
                throw new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_SCOPE);
            }
        }
        context.getClaims().audience(Collections.singletonList(ServiceAudience.forClient(clientId).audience()));
    }
}
