package com.commercehub.auth.config;

import com.commercehub.auth.security.ServiceAudience;
import com.nimbusds.jose.jwk.RSAKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class RecipientSecurityConfig {
    @Bean
    @Order(1)
    SecurityFilterChain internalRecipients(HttpSecurity http, RSAKey signingKey,
                                          @Value("${auth.issuer}") String issuer) throws Exception {
        var decoder = NimbusJwtDecoder.withPublicKey(signingKey.toRSAPublicKey()).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(issuer),
                new JwtAudienceValidator(ServiceAudience.AUTH.audience()),
                new JwtClaimValidator<String>("sub", ServiceAudience.NOTIFICATION_CLIENT::equals)));
        return http.securityMatcher("/internal/v1/notification-recipients/**")
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.requestMatchers(HttpMethod.GET, "/internal/v1/notification-recipients/*")
                        .hasAuthority("SCOPE_" + ServiceAudience.RECIPIENT_SCOPE).anyRequest().denyAll())
                .oauth2ResourceServer(resource -> resource.jwt(jwt -> jwt.decoder(decoder))).build();
    }
}
