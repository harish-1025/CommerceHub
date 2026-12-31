package com.commercehub.auth.config;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import com.commercehub.auth.security.ServiceAudience;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.oauth2.server.authorization.JdbcOAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.client.InMemoryRegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;

@Configuration
@EnableConfigurationProperties(ClientSecrets.class)
public class OAuthClientConfig {

    @Bean
    AuthorizationServerSettings serverSettings(@Value("${auth.issuer}") String issuer) {
        return AuthorizationServerSettings.builder().issuer(issuer).build();
    }

    @Bean
    OAuth2AuthorizationService authorizations(JdbcOperations jdbc, RegisteredClientRepository clients) {
        return new JdbcOAuth2AuthorizationService(jdbc, clients);
    }

    @Bean
    RegisteredClientRepository clients(ClientSecrets secrets, @Value("${auth.redirect-uri}") String redirectUri,
                                       PasswordEncoder passwords) {
        RegisteredClient order = baseClient(ServiceAudience.ORDER_CLIENT, passwords.encode(secrets.order()))
                .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                .scope(ServiceAudience.RESERVATION_SCOPE)
                .build();
        var clients = new ArrayList<>(List.of(
                webClient(ServiceAudience.USER, passwords.encode(secrets.user()), redirectUri),
                webClient(ServiceAudience.PRODUCT, passwords.encode(secrets.product()), redirectUri),
                webClient(ServiceAudience.INVENTORY, passwords.encode(secrets.inventory()), redirectUri),
                order));
        if (secrets.cart() != null) {
            clients.add(webClient(ServiceAudience.CART, passwords.encode(secrets.cart()), redirectUri));
        }
        if (secrets.orderWeb() != null) {
            clients.add(webClient(ServiceAudience.ORDER, passwords.encode(secrets.orderWeb()), redirectUri));
        }
        if (secrets.orderCart() != null) {
            clients.add(baseClient(ServiceAudience.CART_READER, passwords.encode(secrets.orderCart()))
                    .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                    .scope("cart.checkout.read").build());
        }
        if (secrets.paymentWeb() != null) {
            clients.add(webClient(ServiceAudience.PAYMENT, passwords.encode(secrets.paymentWeb()), redirectUri));
        }
        if (secrets.paymentOrder() != null) {
            clients.add(baseClient(ServiceAudience.PAYMENT_ORDER, passwords.encode(secrets.paymentOrder()))
                    .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS).scope("orders.settle").build());
        }
        if (secrets.notificationRecipient() != null) {
            clients.add(baseClient(ServiceAudience.NOTIFICATION_CLIENT, passwords.encode(secrets.notificationRecipient()))
                    .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                    .scope(ServiceAudience.RECIPIENT_SCOPE).build());
        }
        return new InMemoryRegisteredClientRepository(clients);
    }

    private RegisteredClient webClient(ServiceAudience service, String secretHash, String redirectUri) {
        return baseClient(service.webClientId(), secretHash)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
                .redirectUri(redirectUri)
                .clientSettings(ClientSettings.builder().requireProofKey(true).requireAuthorizationConsent(false).build())
                .scope(OidcScopes.OPENID)
                .scopes(scopes -> scopes.addAll(service.interactiveScopes()))
                .build();
    }

    private RegisteredClient.Builder baseClient(String id, String secretHash) {
        return RegisteredClient.withId(id)
                .clientId(id)
                .clientSecret(secretHash)
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .tokenSettings(TokenSettings.builder()
                        .accessTokenTimeToLive(Duration.ofMinutes(5))
                        .refreshTokenTimeToLive(Duration.ofHours(8))
                        .reuseRefreshTokens(false)
                        .build());
    }
}
