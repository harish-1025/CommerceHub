package com.commercehub.discovery.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.util.Assert;

@Configuration
public class RegistrySecurityConfig {

    @Bean
    UserDetailsService registryUser(@Value("${discovery.username}") String username,
                                    @Value("${discovery.password}") String password) {
        Assert.hasText(username, "Set DISCOVERY_USERNAME to a non-blank registry username");
        Assert.hasText(password, "Set DISCOVERY_PASSWORD before starting the registry");
        String hash = PasswordEncoderFactories.createDelegatingPasswordEncoder().encode(password);
        return new InMemoryUserDetailsManager(User.withUsername(username).password(hash).roles("REGISTRY").build());
    }

    @Bean
    SecurityFilterChain registrySecurity(HttpSecurity http) throws Exception {
        return http
                .authorizeHttpRequests(routes -> routes
                        .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        .anyRequest().hasRole("REGISTRY"))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // Eureka clients make authenticated lease and registration requests without a browser session.
                .csrf(csrf -> csrf.ignoringRequestMatchers("/eureka/**"))
                .httpBasic(Customizer.withDefaults())
                .build();
    }
}
