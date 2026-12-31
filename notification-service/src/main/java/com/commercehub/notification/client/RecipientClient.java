package com.commercehub.notification.client;

import java.util.UUID;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class RecipientClient {
    record Recipient(String email) {}

    private final OAuth2AuthorizedClientManager tokens;
    private final RestClient http;

    public RecipientClient(OAuth2AuthorizedClientManager tokens, RestClient recipientHttp) {
        this.tokens = tokens;
        this.http = recipientHttp;
    }

    public String email(UUID accountId) {
        var client = tokens.authorize(OAuth2AuthorizeRequest.withClientRegistrationId("recipients")
                .principal("notification-service").build());
        if (client == null) throw new IllegalStateException("Recipient token unavailable");
        var recipient = http.get().uri("/internal/v1/notification-recipients/{id}", accountId)
                .headers(h -> h.setBearerAuth(client.getAccessToken().getTokenValue())).retrieve().body(Recipient.class);
        if (recipient == null || recipient.email() == null) throw new IllegalStateException("Missing recipient");
        return recipient.email();
    }
}
