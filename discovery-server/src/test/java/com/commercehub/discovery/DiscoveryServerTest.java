package com.commercehub.discovery;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "discovery.password=test-registry-password")
class DiscoveryServerTest {

    @LocalServerPort
    private int port;

    @Test
    void exposesHealthAndRequiresRegistryCredentialsForTheDashboardAndApi() throws Exception {
        try (var http = HttpClient.newHttpClient()) {
            assertThat(get(http, "/actuator/health", false).statusCode()).isEqualTo(200);
            assertThat(get(http, "/", false).statusCode()).isEqualTo(401);
            assertThat(get(http, "/eureka/apps", false).statusCode()).isEqualTo(401);
            var dashboard = get(http, "/", true);
            assertThat(dashboard.statusCode()).isEqualTo(200);
            assertThat(dashboard.body()).containsIgnoringCase("Eureka");
            var registry = get(http, "/eureka/apps", true);
            assertThat(registry.statusCode()).isEqualTo(200);
            assertThat(registry.body()).contains("applications").doesNotContain("DISCOVERY-SERVER");
        }
    }

    private HttpResponse<String> get(HttpClient client, String path, boolean authenticated) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Accept", path.equals("/") ? "text/html" : "application/json");
        if (authenticated) {
            String credentials = Base64.getEncoder().encodeToString(
                    "registry:test-registry-password".getBytes(StandardCharsets.UTF_8));
            request.header("Authorization", "Basic " + credentials);
        }
        return client.send(request.GET().build(), HttpResponse.BodyHandlers.ofString());
    }
}
