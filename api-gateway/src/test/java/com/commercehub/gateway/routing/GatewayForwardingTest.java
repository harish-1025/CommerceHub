package com.commercehub.gateway.routing;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.cloud.gateway.filter.ratelimit.RateLimiter;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import reactor.core.publisher.Mono;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "eureka.client.enabled=false")
class GatewayForwardingTest {

    private static final AtomicReference<Headers> RECEIVED = new AtomicReference<>();
    private static HttpServer backend;

    @LocalServerPort int port;
    @MockitoBean RedisRateLimiter limiter;
    @MockitoBean ReactiveJwtDecoder decoder;

    @DynamicPropertySource
    static void attachBackend(DynamicPropertyRegistry properties) throws IOException {
        backend = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        backend.createContext("/", exchange -> {
            try (exchange) {
                RECEIVED.set(exchange.getRequestHeaders());
                exchange.getResponseHeaders().add("Set-Cookie", "backend-session=test-only; HttpOnly");
                exchange.sendResponseHeaders(204, -1);
            }
        });
        backend.start();
        for (String name : List.of("product-service", "user-service")) {
            properties.add("spring.cloud.discovery.client.simple.instances." + name + "[0].uri",
                    () -> "http://127.0.0.1:" + backend.getAddress().getPort());
        }
    }

    @BeforeEach
    void allowTestTraffic() {
        given(limiter.isAllowed(anyString(), anyString()))
                .willReturn(Mono.just(new RateLimiter.Response(true, Map.of())));
    }

    @AfterAll
    static void stopBackend() {
        if (backend != null) {
            backend.stop(0);
        }
    }

    @Test
    void publicRouteStripsCredentialsAndPreservesTheStorefrontHostAndCorsOrigin() throws Exception {
        var response = request("/api/v1/products");
        assertThat(response.statusCode()).isEqualTo(204);
        assertThat(RECEIVED.get().getFirst("Authorization")).isNull();
        assertThat(RECEIVED.get().getFirst("Cookie")).isNull();
        assertThat(RECEIVED.get().getFirst("Host")).isEqualTo("127.0.0.1:" + port);
        assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
        assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).contains("http://localhost:3000");
    }

    @Test
    void protectedRouteForwardsTheOriginalBearerAndRemovesCookiesInBothDirections() throws Exception {
        var jwt = Jwt.withTokenValue("fixture-token").header("alg", "RS256")
                .subject("shopper").claim("aud", List.of("user-service")).build();
        given(decoder.decode("fixture-token")).willReturn(Mono.just(jwt));
        var response = request("/api/v1/users/me");
        assertThat(response.statusCode()).isEqualTo(204);
        assertThat(RECEIVED.get().getFirst("Authorization")).isEqualTo("Bearer fixture-token");
        assertThat(RECEIVED.get().getFirst("Cookie")).isNull();
        assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
    }

    private HttpResponse<Void> request(String path) throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                    .header("Authorization", "Bearer fixture-token")
                    .header("Cookie", "browser-session=test-only")
                    .header("Origin", "http://localhost:3000")
                    .GET().build();
            return client.send(request, HttpResponse.BodyHandlers.discarding());
        }
    }
}
