package com.commercehub.order.client;

import com.commercehub.order.exception.DependencyException;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.stereotype.Component;

@Component
public class ServiceCredentials {
    private final OAuth2AuthorizedClientManager tokens;

    public ServiceCredentials(OAuth2AuthorizedClientManager tokens) {
        this.tokens = tokens;
    }

    public String token(String registration) {
        try {
            var client = tokens.authorize(OAuth2AuthorizeRequest.withClientRegistrationId(registration)
                    .principal("order-service").build());
            if (client == null) {
                throw new DependencyException("Auth Service");
            }
            return client.getAccessToken().getTokenValue();
        } catch (OAuth2AuthorizationException error) {
            throw new DependencyException("Auth Service", error);
        }
    }
}
