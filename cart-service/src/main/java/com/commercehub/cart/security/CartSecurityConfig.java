package com.commercehub.cart.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.util.StringUtils;

@Configuration
public class CartSecurityConfig {
    @Bean
    SecurityFilterChain cartSecurity(HttpSecurity http) throws Exception {
        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(routes -> routes
                        .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        .requestMatchers(HttpMethod.GET, "/internal/v1/checkout-carts/*")
                                .access((auth, request) -> new AuthorizationDecision(auth.get() instanceof JwtAuthenticationToken token
                                        && "commercehub-order-cart".equals(token.getToken().getSubject())
                                        && token.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("SCOPE_cart.checkout.read"))))
                        .requestMatchers("/api/v1/cart", "/api/v1/cart/**").access((auth, request) ->
                                new AuthorizationDecision(auth.get() instanceof JwtAuthenticationToken token
                                        && token.getToken().getIssuer() != null
                                        && StringUtils.hasText(token.getToken().getSubject())
                                        && token.getAuthorities().stream()
                                                .anyMatch(a -> a.getAuthority().equals("SCOPE_cart.self"))))
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth -> oauth.jwt(Customizer.withDefaults()))
                .build();
    }
}
