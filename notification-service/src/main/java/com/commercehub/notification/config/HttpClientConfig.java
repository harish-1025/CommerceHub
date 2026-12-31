package com.commercehub.notification.config;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.oauth2.client.*;
import org.springframework.security.oauth2.client.endpoint.RestClientClientCredentialsTokenResponseClient;
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter;
import org.springframework.web.client.RestClient;

@Configuration
public class HttpClientConfig {
    private RestClient.Builder builder() {
        var transport = new SimpleClientHttpRequestFactory();
        transport.setConnectTimeout(Duration.ofSeconds(2));
        transport.setReadTimeout(Duration.ofSeconds(3));
        return RestClient.builder().requestFactory(transport);
    }

    @Bean
    RestClient recipientHttp(@Value("${notification.issuer}") String issuer) {
        return builder().baseUrl(issuer).build();
    }

    @Bean
    OAuth2AuthorizedClientManager serviceTokens(ClientRegistrationRepository clients, OAuth2AuthorizedClientService store) {
        var tokenHttp = builder().configureMessageConverters(converters ->
                converters.addCustomConverter(new OAuth2AccessTokenResponseHttpMessageConverter()))
                .defaultStatusHandler(new OAuth2ErrorResponseErrorHandler()).build();
        var responseClient = new RestClientClientCredentialsTokenResponseClient();
        responseClient.setRestClient(tokenHttp);
        var manager = new AuthorizedClientServiceOAuth2AuthorizedClientManager(clients, store);
        manager.setAuthorizedClientProvider(OAuth2AuthorizedClientProviderBuilder.builder()
                .clientCredentials(grant -> grant.accessTokenResponseClient(responseClient)).build());
        return manager;
    }
}
