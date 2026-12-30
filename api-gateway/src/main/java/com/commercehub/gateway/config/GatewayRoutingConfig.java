package com.commercehub.gateway.config;

import java.util.Locale;

import com.commercehub.gateway.routing.StorefrontRoute;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;

@Configuration
public class GatewayRoutingConfig {

    @Bean
    RouteLocator storefrontRoutes(RouteLocatorBuilder builder, RedisRateLimiter limiter, KeyResolver clientKey) {
        var routes = builder.routes();
        for (var route : StorefrontRoute.values()) {
            routes.route(route.name().toLowerCase(Locale.ROOT), predicate -> predicate.predicate(route::matches)
                    .filters(filters -> {
                        filters.preserveHostHeader()
                                .removeRequestHeader(HttpHeaders.COOKIE)
                                .removeResponseHeader(HttpHeaders.SET_COOKIE)
                                .requestRateLimiter(config -> config.setRateLimiter(limiter).setKeyResolver(clientKey));
                        if (route.isPublic()) {
                            filters.removeRequestHeader(HttpHeaders.AUTHORIZATION);
                        }
                        return filters;
                    })
                    .uri("lb://" + route.backend().serviceId()));
        }
        return routes.build();
    }
}
