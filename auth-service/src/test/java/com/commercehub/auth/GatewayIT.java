package com.commercehub.auth;

import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.utility.MountableFile;

import static com.commercehub.auth.OAuthTestClient.*;
import static org.assertj.core.api.Assertions.assertThat;

class GatewayIT extends AuthServerFixture {

    @Container
    static final GenericContainer<?> REGISTRY = new GenericContainer<>("eclipse-temurin:21-jre")
            .withCopyFileToContainer(MountableFile.forHostPath(GatewayProcess.jar("discovery-server")), "/registry.jar")
            .withEnv("DISCOVERY_BIND_ADDRESS", "0.0.0.0")
            .withEnv("DISCOVERY_PASSWORD", "gateway-test-registry")
            .withEnv("EUREKA_SERVER_USE_READ_ONLY_RESPONSE_CACHE", "false")
            .withExposedPorts(8761)
            .withCommand("java", "-Xmx256m", "-jar", "/registry.jar")
            .waitingFor(Wait.forHttp("/actuator/health").forStatusCode(200))
            .withStartupTimeout(Duration.ofMinutes(2));

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7.4-alpine").withExposedPorts(6379);

    private static final int GATEWAY_PORT = availablePort();
    private static final String EDGE = "http://127.0.0.1:" + GATEWAY_PORT;
    @Autowired
    private JdbcClient accounts;

    private final OAuthTestClient shopper = new OAuthTestClient();

    @DynamicPropertySource
    static void registerAuth(DynamicPropertyRegistry settings) {
        settings.add("eureka.client.enabled", () -> true);
        settings.add("eureka.client.service-url.defaultZone", GatewayIT::registryUrl);
        settings.add("eureka.instance.hostname", () -> "127.0.0.1");
    }

    @Test
    void storefrontUsesDiscoveredServicesAndOnlyForwardsAuthorizedRequests() throws Exception {
        try (var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
             var gateway = GatewayProcess.start("api-gateway", gatewaySettings());
             var user = GatewayProcess.start("User-Service", serviceSettings("users"))) {
            awaitStatus(http, "/actuator/health", 200, gateway);
            String customerToken;
            int catalogPort = availablePort();
            var catalogSettings = serviceSettings("catalog");
            catalogSettings.put("SERVER_PORT", Integer.toString(catalogPort));
            var inventorySettings = serviceSettings("inventory");
            inventorySettings.put("PRODUCT_SERVICE_URL", "http://127.0.0.1:" + catalogPort);
            try (var product = GatewayProcess.start("product-service", catalogSettings);
                 var inventory = GatewayProcess.start("inventory-service", inventorySettings)) {
                awaitStatus(http, "/api/v1/products", 200, product);
                var catalog = body(shopper.json("GET", EDGE + "/api/v1/products?size=3", null, null), 200);
                assertThat(catalog.required("size").asInt()).isEqualTo(3);

                customerToken = verifyCustomerFlow(http, user);
                awaitStatus(http, "/api/v1/inventory/availability/UNSTOCKED", 404, inventory);
                var scenarios = new StorefrontLifecycles(EDGE, accounts);
                scenarios.customerAndStaffManageProfiles();
                scenarios.sellerPublishesAndStaffStocksAProduct();
                verifyInventoryAndRateLimit(http, inventory);
                verifyCors(http);
                for (String path : new String[]{"/internal/v1/reservations", "/eureka/apps", "/actuator/gateway/routes"}) {
                    assertThat(shopper.json("POST", EDGE + path, "{}", null).statusCode()).as(path).isEqualTo(404);
                }
            }
            awaitStatus(http, "/api/v1/products", 503, gateway);
            String sellerRoute = EDGE + "/api/v1/seller/products/1";
            assertThat(shopper.json("GET", sellerRoute, null, customerToken).statusCode()).isEqualTo(401);
            var productTokens = body(shopper.signIn("gateway-shopper@example.org", "commercehub-web-product-service",
                    PRODUCT_SECRET, "openid"), 200);
            assertThat(shopper.json("GET", sellerRoute, null, productTokens.required("access_token").asString())
                    .statusCode()).isEqualTo(503);

            // The documented limiter policy allows a request to a healthy service during a Redis outage.
            REDIS.stop();
            var signup = JSON.writeValueAsString(Map.of("email", "redis-outage@example.org", "password", PASSWORD));
            body(shopper.json("POST", EDGE + "/api/v1/auth/accounts", signup, null), 201);
        }
    }

    private String verifyCustomerFlow(HttpClient http, GatewayProcess user) throws Exception {
        String email = "gateway-shopper@example.org";
        String accounts = EDGE + "/api/v1/auth/accounts";
        String request = JSON.writeValueAsString(Map.of("email", email, "password", PASSWORD));
        // An invalid registration is safe to repeat while the gateway fills its discovery cache.
        awaitPostStatus(accounts, "{}", null, 400, user);
        body(shopper.json("POST", accounts, request, null), 201);
        String token = body(shopper.signIn(email, USER_CLIENT, "openid users.self"), 200).required("access_token").asString();

        String users = EDGE + "/api/v1/users";
        assertThat(shopper.json("GET", users + "/me", null, null).statusCode()).isEqualTo(401);
        var order = body(shopper.postForm("/oauth2/token", Map.of("grant_type", "client_credentials",
                "scope", "inventory.reserve"), basic("commercehub-order", ORDER_SECRET)), 200);
        assertThat(shopper.json("GET", users + "/me", null, order.required("access_token").asString()).statusCode())
                .isEqualTo(401);
        var payload = JSON.writeValueAsString(Map.of("email", email, "fullName", "Gateway Shopper"));
        // A profile create is retry-safe at User Service; wait using a read before asserting the first write.
        awaitReadStatus(http, users + "/me", token, 404, user);
        var created = shopper.json("POST", users, payload, token);
        body(created, 201);
        assertThat(created.headers().firstValue("Location")).contains(users + "/me");
        assertThat(body(shopper.json("GET", users + "/me", null, token), 200).required("email").asString()).isEqualTo(email);
        assertThat(shopper.json("GET", users, null, token).statusCode()).isEqualTo(403);
        return token;
    }

    private void verifyInventoryAndRateLimit(HttpClient http, GatewayProcess inventory) throws Exception {
        String path = "/api/v1/inventory/availability/UNSTOCKED";
        boolean limited = false;
        for (int i = 0; i < 60; i++) {
            var response = shopper.json("GET", EDGE + path, null, null);
            if (response.statusCode() == 429) {
                limited = true;
                break;
            }
            assertThat(response.statusCode()).isEqualTo(404);
        }
        assertThat(limited).as("Redis limits the public availability route").isTrue();
        assertThat(shopper.json("GET", EDGE + "/api/v1/categories", null, null).statusCode()).isEqualTo(200);
        awaitStatus(http, path, 404, inventory);
    }

    private void verifyCors(HttpClient http) throws Exception {
        for (String origin : new String[]{"http://localhost:3000", "https://other.example"}) {
            var request = HttpRequest.newBuilder(URI.create(EDGE + "/api/v1/users/me"))
                    .header("Origin", origin).header("Access-Control-Request-Method", "GET")
                    .header("Access-Control-Request-Headers", "Authorization")
                    .method("OPTIONS", HttpRequest.BodyPublishers.noBody()).build();
            var response = http.send(request, HttpResponse.BodyHandlers.discarding());
            if (origin.equals("http://localhost:3000")) {
                assertThat(response.statusCode()).isEqualTo(200);
                assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).contains(origin);
            } else {
                assertThat(response.statusCode()).isEqualTo(403);
                assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
            }
        }
    }

    private void awaitStatus(HttpClient http, String path, int expected, GatewayProcess child) throws Exception {
        awaitReadStatus(http, EDGE + path, null, expected, child);
    }

    private void awaitReadStatus(HttpClient http, String url, String token, int expected, GatewayProcess child) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10)).GET();
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        var request = builder.build();
        await(() -> http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode(), expected, child, url);
    }

    private void awaitPostStatus(String url, String payload, String token, int expected, GatewayProcess child) throws Exception {
        await(() -> shopper.json("POST", url, payload, token).statusCode(), expected, child, url);
    }

    private void await(java.util.concurrent.Callable<Integer> probe, int expected, GatewayProcess child, String url) throws Exception {
        Instant deadline = Instant.now().plusSeconds(150);
        int last = 0;
        do {
            child.checkRunning();
            try {
                last = probe.call();
                if (last == expected) {
                    return;
                }
            } catch (ConnectException starting) {
                // The process can be alive before Netty binds its socket.
            }
            Thread.sleep(1000);
        } while (Instant.now().isBefore(deadline));
        throw new AssertionError("Expected HTTP " + expected + " for " + url + ", last status " + last);
    }

    private static String registryUrl() {
        return "http://registry:gateway-test-registry@" + REGISTRY.getHost() + ":" + REGISTRY.getMappedPort(8761) + "/eureka/";
    }

    private Map<String, String> gatewaySettings() {
        var env = commonSettings();
        env.put("SERVER_PORT", Integer.toString(GATEWAY_PORT));
        env.put("GATEWAY_REDIS_HOST", REDIS.getHost());
        env.put("GATEWAY_REDIS_PORT", REDIS.getMappedPort(6379).toString());
        env.put("GATEWAY_REQUESTS_PER_SECOND", "1");
        env.put("GATEWAY_BURST_CAPACITY", "16");
        env.put("SPRING_CLOUD_LOADBALANCER_CACHE_ENABLED", "false");
        return env;
    }

    private Map<String, String> serviceSettings(String database) throws Exception {
        var created = DATABASE.execInContainer("createdb", "-U", DATABASE.getUsername(), database);
        assertThat(created.getExitCode()).isZero();
        var env = commonSettings();
        env.put("SERVER_PORT", "0");
        env.put("SPRING_DATASOURCE_URL", "jdbc:postgresql://" + DATABASE.getHost() + ":"
                + DATABASE.getMappedPort(5432) + "/" + database);
        env.put("SPRING_DATASOURCE_USERNAME", DATABASE.getUsername());
        env.put("SPRING_DATASOURCE_PASSWORD", DATABASE.getPassword());
        return env;
    }

    private HashMap<String, String> commonSettings() {
        var env = new HashMap<String, String>();
        env.put("SERVER_ADDRESS", "127.0.0.1");
        env.put("OIDC_ISSUER_URI", ISSUER);
        env.put("OIDC_AUDIENCE", "user-service");
        env.put("DISCOVERY_ENABLED", "true");
        env.put("EUREKA_SERVICE_URL", registryUrl());
        env.put("EUREKA_INSTANCE_HOSTNAME", "127.0.0.1");
        env.put("EUREKA_CLIENT_REGISTRY_FETCH_INTERVAL_SECONDS", "2");
        return env;
    }
}
