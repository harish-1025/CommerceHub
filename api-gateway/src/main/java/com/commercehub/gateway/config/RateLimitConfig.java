package com.commercehub.gateway.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.util.Assert;
import reactor.core.publisher.Mono;

@Configuration
public class RateLimitConfig {

    @Bean
    RedisRateLimiter storefrontRateLimiter(@Value("${gateway.rate-limit.per-second}") int perSecond,
                                          @Value("${gateway.rate-limit.burst}") int burst) {
        Assert.isTrue(perSecond > 0 && burst > 0, "Gateway rate and burst must both be positive");
        return new RedisRateLimiter(perSecond, burst);
    }

    @Bean
    KeyResolver clientKey() {
        return exchange -> exchange.getPrincipal()
                .ofType(JwtAuthenticationToken.class)
                .map(JwtAuthenticationToken::getName)
                .map(subject -> "account:" + subject)
                .switchIfEmpty(Mono.fromSupplier(() -> {
                    var remote = exchange.getRequest().getRemoteAddress();
                    return remote == null ? null : "ip:" + remote.getAddress().getHostAddress();
                }));
    }
}
