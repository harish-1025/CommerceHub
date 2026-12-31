package com.commercehub.payment.client;

import com.commercehub.payment.exception.PaymentUnavailable;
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
                    .principal("payment-service").build());
            if (client == null) {
                throw new PaymentUnavailable("Auth Service is unavailable");
            }
            return client.getAccessToken().getTokenValue();
        } catch (OAuth2AuthorizationException error) {
            throw new PaymentUnavailable("Auth Service is unavailable", error);
        }
    }
}
