package com.commercehub.gateway.config;

import java.util.Map;
import java.util.function.Predicate;

import com.commercehub.gateway.routing.Backend;
import com.commercehub.gateway.routing.StorefrontRoute;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.ReactiveAuthenticationManager;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtReactiveAuthenticationManager;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.security.web.server.savedrequest.NoOpServerRequestCache;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@Configuration
public class GatewaySecurityConfig {

    @Bean
    @Order(1)
    SecurityWebFilterChain protectedRoutes(ServerHttpSecurity http, ReactiveJwtDecoder decoder,
                                           @Value("${gateway.audiences.user}") String userAudience,
                                           @Value("${gateway.audiences.product}") String productAudience,
                                           @Value("${gateway.audiences.inventory}") String inventoryAudience,
                                           @Value("${gateway.audiences.cart}") String cartAudience,
                                           @Value("${gateway.audiences.order}") String orderAudience,
                                           @Value("${gateway.audiences.payment}") String paymentAudience) {
        var managers = Map.of(Backend.USER, manager(decoder, userAudience),
                Backend.PRODUCT, manager(decoder, productAudience),
                Backend.INVENTORY, manager(decoder, inventoryAudience), Backend.CART, manager(decoder, cartAudience),
                Backend.ORDER, manager(decoder, orderAudience), Backend.PAYMENT, manager(decoder, paymentAudience));

        return apiSecurity(http)
                .securityMatcher(matching(route -> !route.isPublic()))
                .authorizeExchange(routes -> routes.anyExchange().authenticated())
                .oauth2ResourceServer(oauth -> oauth.authenticationManagerResolver(exchange ->
                        Mono.justOrEmpty(StorefrontRoute.find(exchange).map(route -> managers.get(route.backend())))))
                .build();
    }

    @Bean
    @Order(2)
    SecurityWebFilterChain publicRoutes(ServerHttpSecurity http) {
        return apiSecurity(http)
                .authorizeExchange(routes -> routes
                        .pathMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        .matchers(matching(StorefrontRoute::isPublic)).permitAll()
                        .anyExchange().denyAll())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((exchange, error) -> notFound(exchange))
                        .accessDeniedHandler((exchange, error) -> notFound(exchange)))
                .build();
    }

    private ServerHttpSecurity apiSecurity(ServerHttpSecurity http) {
        return http.cors(Customizer.withDefaults())
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .logout(ServerHttpSecurity.LogoutSpec::disable)
                .requestCache(cache -> cache.requestCache(NoOpServerRequestCache.getInstance()))
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance());
    }

    private ServerWebExchangeMatcher matching(Predicate<StorefrontRoute> condition) {
        return exchange -> StorefrontRoute.find(exchange).filter(condition).isPresent()
                ? ServerWebExchangeMatcher.MatchResult.match() : ServerWebExchangeMatcher.MatchResult.notMatch();
    }

    private ReactiveAuthenticationManager manager(ReactiveJwtDecoder decoder, String audience) {
        return new JwtReactiveAuthenticationManager(token -> decoder.decode(token)
                .filter(jwt -> jwt.getAudience() != null && jwt.getAudience().contains(audience))
                .switchIfEmpty(Mono.error(new BadJwtException("This access token is for a different service"))));
    }

    private Mono<Void> notFound(ServerWebExchange exchange) {
        exchange.getResponse().setStatusCode(HttpStatus.NOT_FOUND);
        return exchange.getResponse().setComplete();
    }
}
