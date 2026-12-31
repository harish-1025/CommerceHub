package com.commercehub.payment.security;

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
public class PaymentSecurityConfig {
    @Bean
    SecurityFilterChain paymentSecurity(HttpSecurity http) throws Exception {
        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(routes -> routes
                        .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        .requestMatchers(HttpMethod.POST, "/webhooks/v1/razorpay").permitAll()
                        .requestMatchers("/api/v1/payments", "/api/v1/payments/**").access((auth, request) ->
                                new AuthorizationDecision(auth.get() instanceof JwtAuthenticationToken token
                                        && token.getToken().getIssuer() != null
                                        && StringUtils.hasText(token.getToken().getSubject())
                                        && token.getAuthorities().stream()
                                                .anyMatch(a -> a.getAuthority().equals("SCOPE_payments.self"))))
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth -> oauth.jwt(Customizer.withDefaults()))
                .build();
    }
}
