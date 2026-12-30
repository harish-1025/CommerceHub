package com.commercehub.inventory.config;

import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

@Configuration
public class ApiSecurity {
    @Bean
    SecurityFilterChain inventoryApi(HttpSecurity http) throws Exception {
        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(routes -> routes
                        .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/inventory/availability/*").permitAll()
                        .requestMatchers("/api/v1/inventory/stock/**").access(scopedIdentity("inventory.adjust"))
                        .requestMatchers("/internal/v1/reservations", "/internal/v1/reservations/**")
                        .access(scopedIdentity("inventory.reserve"))
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth -> oauth.jwt(Customizer.withDefaults()))
                .build();
    }

    private AuthorizationManager<RequestAuthorizationContext> scopedIdentity(String scope) {
        return (authentication, context) -> {
            if (!(authentication.get() instanceof JwtAuthenticationToken token)
                    || token.getToken().getIssuer() == null || token.getToken().getSubject() == null
                    || token.getToken().getSubject().isBlank()) {
                return new AuthorizationDecision(false);
            }
            boolean granted = token.getAuthorities().stream()
                    .anyMatch(authority -> authority.getAuthority().equals("SCOPE_" + scope));
            return new AuthorizationDecision(granted);
        };
    }
}
