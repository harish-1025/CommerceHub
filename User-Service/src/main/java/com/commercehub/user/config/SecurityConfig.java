package com.commercehub.user.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorityAuthorizationManager;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationManagers;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

@Configuration
public class SecurityConfig {
    @Bean
    SecurityFilterChain userApi(HttpSecurity http) throws Exception {
        AuthorizationManager<RequestAuthorizationContext> hasIdentity =
                (auth, context) -> new AuthorizationDecision(auth.get() instanceof JwtAuthenticationToken token
                        && token.getToken().getIssuer() != null
                        && token.getToken().getSubject() != null
                        && !token.getToken().getSubject().isBlank());

        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(routes -> routes
                        .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/users").access(hasIdentity)
                        .requestMatchers("/api/v1/users/me/seller-profile")
                        .access(AuthorizationManagers.allOf(hasIdentity,
                                AuthorityAuthorizationManager.hasAuthority("SCOPE_seller.profile")))
                        .requestMatchers("/api/v1/users/me", "/api/v1/users/me/addresses",
                                "/api/v1/users/me/addresses/*").access(hasIdentity)
                        .requestMatchers("/api/v1/users", "/api/v1/users/**").hasAuthority("SCOPE_users.admin")
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth -> oauth.jwt(Customizer.withDefaults()))
                .build();
    }
}
