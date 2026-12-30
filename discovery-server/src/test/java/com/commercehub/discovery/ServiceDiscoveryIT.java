package com.commercehub.discovery;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "discovery.password=test-registry-password", "eureka.server.use-read-only-response-cache=false"
})
class ServiceDiscoveryIT {

    @Container
    static final PostgreSQLContainer DATABASE = new PostgreSQLContainer("postgres:17");

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String BASIC = "Basic " + Base64.getEncoder().encodeToString(
            "registry:test-registry-password".getBytes(StandardCharsets.UTF_8));

    @LocalServerPort
    private int registryPort;

    @TempDir
    private Path temp;

    @Test
    void resolvesAllFourServicesByNameAndRemovesAStoppedInstance() throws Exception {
        int authPort;
        try (var socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            authPort = socket.getLocalPort();
        }
        String issuer = "http://127.0.0.1:" + authPort;
        var authSettings = settings("auth", issuer);
        authSettings.put("SERVER_PORT", Integer.toString(authPort));
        authSettings.putAll(signingSettings());

        try (var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
             var auth = ServiceProcess.start("auth-service", authSettings);
             var user = ServiceProcess.start("User-Service", settings("users", issuer));
             var inventory = ServiceProcess.start("inventory-service", settings("inventory", issuer))) {
            try (var product = ServiceProcess.start("product-service", settings("catalog", issuer))) {
                URI catalog = resolve(http, "product-service", product);
                var page = get(http, catalog.resolve("/api/v1/products"), false);
                assertThat(page.statusCode()).isEqualTo(200);
                assertThat(JSON.readTree(page.body()).required("totalItems").asLong()).isZero();

                URI identity = resolve(http, "auth-service", auth);
                var metadata = get(http, identity.resolve("/.well-known/openid-configuration"), false);
                assertThat(metadata.statusCode()).isEqualTo(200);
                assertThat(JSON.readTree(metadata.body()).required("issuer").asString()).isEqualTo(issuer);

                URI profiles = resolve(http, "user-service", user);
                assertThat(get(http, profiles.resolve("/api/v1/users/me"), false).statusCode()).isEqualTo(401);
                URI stock = resolve(http, "inventory-service", inventory);
                assertThat(get(http, stock.resolve("/api/v1/inventory/stock/example"), false).statusCode()).isEqualTo(401);
            }
            awaitRemoval(http, "product-service");
        }
    }

    private Map<String, String> settings(String database, String issuer) throws Exception {
        var created = DATABASE.execInContainer("createdb", "-U", DATABASE.getUsername(), database);
        assertThat(created.getExitCode()).as("create test database %s", database).isZero();

        var env = new HashMap<String, String>();
        env.put("SPRING_DATASOURCE_URL", "jdbc:postgresql://" + DATABASE.getHost() + ":"
                + DATABASE.getMappedPort(5432) + "/" + database);
        env.put("SPRING_DATASOURCE_USERNAME", DATABASE.getUsername());
        env.put("SPRING_DATASOURCE_PASSWORD", DATABASE.getPassword());
        env.put("OIDC_ISSUER_URI", issuer);
        env.put("OIDC_AUDIENCE", "user-service");
        env.put("SERVER_ADDRESS", "127.0.0.1");
        env.put("SERVER_PORT", "0");
        env.put("DISCOVERY_ENABLED", "true");
        env.put("MANAGEMENT_ENDPOINT_HEALTH_SHOW_COMPONENTS", "always");
        env.put("EUREKA_SERVICE_URL", "http://registry:test-registry-password@127.0.0.1:" + registryPort + "/eureka/");
        env.put("EUREKA_INSTANCE_HOSTNAME", "127.0.0.1");
        return env;
    }

    private Map<String, String> signingSettings() throws Exception {
        Path store = temp.resolve("auth.p12");
        var keytool = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "keytool").toString(),
                "-genkeypair", "-storetype", "PKCS12", "-keystore", store.toString(),
                "-storepass:env", "TEST_STORE_PASSWORD", "-alias", "commercehub", "-keyalg", "RSA",
                "-keysize", "2048", "-dname", "CN=Discovery Test", "-validity", "1");
        keytool.environment().put("TEST_STORE_PASSWORD", "test-keystore-pass");
        assertThat(keytool.inheritIO().start().waitFor()).isZero();
        return Map.of("AUTH_KEY_STORE", store.toUri().toString(), "AUTH_KEY_PASSWORD", "test-keystore-pass",
                "AUTH_USER_CLIENT_SECRET", "discovery-test-user-secret",
                "AUTH_PRODUCT_CLIENT_SECRET", "discovery-test-product-secret",
                "AUTH_INVENTORY_CLIENT_SECRET", "discovery-test-inventory-secret",
                "AUTH_ORDER_CLIENT_SECRET", "discovery-test-order-secret");
    }

    private URI resolve(HttpClient http, String service, ServiceProcess process) throws Exception {
        Instant deadline = Instant.now().plusSeconds(150);
        String lastObservation = "no registered instance";
        do {
            process.checkRunning();
            var response = get(http, registryEntry(service), true);
            if (response.statusCode() == 200) {
                JsonNode instances = JSON.readTree(response.body()).required("application").required("instance");
                for (JsonNode instance : instances) {
                    String registryStatus = instance.required("status").asString();
                    URI health = URI.create(instance.required("healthCheckUrl").asString());
                    try {
                        var probe = get(http, health, false);
                        lastObservation = "registry=" + registryStatus + ", health=" + probe.statusCode() + " " + probe.body();
                        if ("UP".equals(registryStatus) && probe.statusCode() == 200
                                && "UP".equals(JSON.readTree(probe.body()).required("status").asString())) {
                            return URI.create(instance.required("homePageUrl").asString());
                        }
                    } catch (java.net.ConnectException starting) {
                        lastObservation = "registry=" + registryStatus + ", health endpoint still starting";
                    }
                }
            } else {
                assertThat(response.statusCode()).as("%s lookup", service).isEqualTo(404);
            }
            Thread.sleep(500);
        } while (Instant.now().isBefore(deadline));
        throw new AssertionError("Timed out waiting for " + service + " to become ready: " + lastObservation);
    }

    private void awaitRemoval(HttpClient http, String service) throws Exception {
        Instant deadline = Instant.now().plusSeconds(30);
        do {
            int status = get(http, registryEntry(service), true).statusCode();
            if (status == 404) {
                return;
            }
            assertThat(status).isEqualTo(200);
            Thread.sleep(500);
        } while (Instant.now().isBefore(deadline));
        throw new AssertionError("Still registered after graceful shutdown: " + service);
    }

    private URI registryEntry(String service) {
        return URI.create("http://127.0.0.1:" + registryPort + "/eureka/apps/" + service);
    }

    private HttpResponse<String> get(HttpClient client, URI uri, boolean registry) throws Exception {
        var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(8)).header("Accept", "application/json");
        if (registry) {
            request.header("Authorization", BASIC);
        }
        return client.send(request.GET().build(), HttpResponse.BodyHandlers.ofString());
    }
}
