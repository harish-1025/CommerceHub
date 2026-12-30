package com.commercehub.auth;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static com.commercehub.auth.OAuthTestClient.*;
import static org.assertj.core.api.Assertions.assertThat;

class UserIdentityIT extends AuthServerFixture {

    @Container
    static final PostgreSQLContainer USER_DATABASE = new PostgreSQLContainer("postgres:17");

    @Test
    void registeredCustomerCanCreateAndReadOnlyTheirOwnProfile() throws Exception {
        Path jar = userServiceJar();
        int port = availablePort();
        String users = "http://127.0.0.1:" + port + "/api/v1/users";
        Path log = Path.of("target", "user-service-contract.log");
        ProcessBuilder launch = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-jar", jar.toString());
        launch.environment().putAll(Map.of(
                "SERVER_PORT", String.valueOf(port), "OIDC_ISSUER_URI", ISSUER, "OIDC_AUDIENCE", "user-service",
                "SPRING_DATASOURCE_URL", USER_DATABASE.getJdbcUrl(),
                "SPRING_DATASOURCE_USERNAME", USER_DATABASE.getUsername(),
                "SPRING_DATASOURCE_PASSWORD", USER_DATABASE.getPassword()));
        Process userService = launch.redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            awaitUnauthorized(users + "/me", userService, log);
            var browser = new OAuthTestClient();
            String email = "shopper@example.org";
            body(browser.register(email), 201);
            String token = body(browser.signIn(email, USER_CLIENT, "users.self"), 200).get("access_token").asString();
            String profile = JSON.writeValueAsString(Map.of("email", email, "fullName", "Test Shopper"));
            var created = body(browser.json("POST", users, profile, token), 201);
            assertThat(body(browser.json("POST", users, profile, token), 200).get("id")).isEqualTo(created.get("id"));
            assertThat(body(browser.json("GET", users + "/me", null, token), 200).get("email").asString()).isEqualTo(email);
            assertThat(browser.json("GET", users, null, token).statusCode()).isEqualTo(403);

            var other = new OAuthTestClient();
            String otherEmail = "second-shopper@example.org";
            body(other.register(otherEmail), 201);
            String otherToken = body(other.signIn(otherEmail, USER_CLIENT, "users.self"), 200).get("access_token").asString();
            assertThat(other.json("GET", users + "/me", null, otherToken).statusCode()).isEqualTo(404);
            assertThat(other.json("GET", users + "/" + created.get("id").asLong(), null, otherToken).statusCode())
                    .isEqualTo(403);

            // User Service validates the signed JWT locally. Auth tracks revocation in its own grant store.
            String credentials = basic(USER_CLIENT, USER_SECRET);
            var tokenForm = Map.of("token", token);
            assertThat(browser.postForm("/oauth2/revoke", tokenForm, credentials).statusCode()).isEqualTo(200);
            var introspection = body(browser.postForm("/oauth2/introspect", tokenForm, credentials), 200);
            assertThat(introspection.required("active").asBoolean()).isFalse();
            assertThat(browser.json("GET", users + "/me", null, token).statusCode()).isEqualTo(200);

            var order = body(browser.postForm("/oauth2/token", Map.of("grant_type", "client_credentials",
                    "scope", "inventory.reserve"), basic("commercehub-order", ORDER_SECRET)), 200);
            assertThat(browser.json("GET", users + "/me", null, order.get("access_token").asString()).statusCode())
                    .isEqualTo(401);
        } finally {
            userService.destroy();
            if (!userService.waitFor(10, TimeUnit.SECONDS)) {
                userService.destroyForcibly().waitFor();
            }
        }
    }

    private Path userServiceJar() throws Exception {
        try (var files = Files.list(Path.of("..", "User-Service", "target"))) {
            return files.filter(path -> path.getFileName().toString().endsWith(".jar")).findFirst()
                    .orElseThrow(() -> new IllegalStateException("Package User-Service before running the user-contract profile."));
        }
    }

    private void awaitUnauthorized(String url, Process service, Path log) throws Exception {
        HttpClient client = HttpClient.newHttpClient();
        Instant deadline = Instant.now().plusSeconds(90);
        var request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(2)).GET().build();
        while (service.isAlive() && Instant.now().isBefore(deadline)) {
            try {
                if (client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode() == 401) {
                    return;
                }
            } catch (java.io.IOException startingUp) {
                // The embedded server has not bound its port yet.
            }
            Thread.sleep(300);
        }
        throw new IllegalStateException("User Service did not become ready. See " + log);
    }
}
