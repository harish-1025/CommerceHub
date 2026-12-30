package com.commercehub.inventory.e2e;

import com.jayway.jsonpath.Configuration;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
class InventoryHttpIT {
    private static final String SKU = "TRAIL-GUIDE";
    private static final String STOCK = "/api/v1/inventory/stock/" + SKU;
    private static final String AVAILABLE = "/api/v1/inventory/availability/" + SKU;
    private static final String RESERVATIONS = "/internal/v1/reservations";
    private static final Duration TOKEN_LIFETIME = Duration.ofMinutes(10);
    private static final Path SCRIPTS = Path.of("../infrastructure/postgres");

    @Container
    static final PostgreSQLContainer database = new PostgreSQLContainer("postgres:17")
            .withEnv("PRODUCT_DB_PASSWORD", "test-only")
            .withEnv("INVENTORY_DB_PASSWORD", "test-only")
            .withCopyFileToContainer(MountableFile.forHostPath(SCRIPTS.resolve("product-db.sql")),
                    "/docker-entrypoint-initdb.d/01-product.sql")
            .withCopyFileToContainer(MountableFile.forHostPath(SCRIPTS.resolve("inventory-db.sql")),
                    "/docker-entrypoint-initdb.d/02-inventory.sql");

    @Test
    void publishedProductThroughStockCommitReleaseAndExpiry() throws Exception {
        try (var issuer = new TestIssuer();
             var product = RunningService.start("product", productJar(), database, issuer,
                     Map.of(), "/api/v1/products", 200);
             var inventory = RunningService.start("inventory", Path.of(System.getProperty("inventory.jar")),
                     database, issuer, Map.of("PRODUCT_SERVICE_URL", product.url(),
                             "INVENTORY_RESERVATION_TTL", "12s", "INVENTORY_EXPIRY_DELAY", "250ms"),
                     "/api/v1/inventory/availability/UNKNOWN", 404);
             var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build()) {
            String staff = issuer.token("warehouse", "inventory.adjust", "inventory-service", TOKEN_LIFETIME);
            String order = issuer.token("order-service", "inventory.reserve", "inventory-service", TOKEN_LIFETIME);
            String seller = issuer.token("seller", "catalog.write", "product-service", TOKEN_LIFETIME);
            String expired = issuer.token("warehouse", "inventory.adjust", "inventory-service", Duration.ofMinutes(-10));
            Api catalog = new Api(client, product.url());
            Api stock = new Api(client, inventory.url());
            initialize(catalog, stock, seller, staff, order, expired);
            verifyHolds(stock, staff, order);
        }
    }

    private static Path productJar() throws IOException {
        try (var files = Files.newDirectoryStream(Path.of("../product-service/target"), "product-service-*.jar")) {
            var jars = new java.util.ArrayList<Path>();
            files.forEach(jars::add);
            assertThat(jars).as("Package the Product Service jar before running the cross-service profile").hasSize(1);
            return jars.getFirst();
        }
    }

    private void initialize(Api catalog, Api stock, String seller, String staff, String order, String expired)
            throws Exception {
        String products = "/api/v1/seller/products";
        var draft = catalog.call("POST", products, 201, seller,
                Map.of("sku", SKU, "details", Map.of("name", "Trail guide", "price", 12, "currency", "USD")));
        Object id = draft.at("$.id");
        var binding = Map.of("productId", id);
        stock.call("PUT", STOCK, 401, null, binding);
        stock.call("PUT", STOCK, 401, seller, binding);
        stock.call("PUT", STOCK, 401, expired, binding);
        stock.call("PUT", STOCK, 403, order, binding);
        stock.call("PUT", STOCK, 404, staff, binding);
        stock.call("GET", AVAILABLE, 404, null, null);
        catalog.call("PUT", products + "/" + id + "/publication", 200, seller, null);
        stock.call("PUT", "/api/v1/inventory/stock/WRONG", 409, staff, binding);
        assertThat(stock.call("PUT", STOCK, 200, staff, binding).at("$.available")).isEqualTo(0);

        String adjustments = STOCK + "/adjustments";
        var delivery = Map.of("delta", 10, "reason", "Delivery");
        UUID key = UUID.randomUUID();
        var receipt = stock.call("POST", adjustments, 200, staff, delivery, key);
        assertThat(receipt.at("$.onHandAfter")).isEqualTo(10);
        assertThat(receipt.at("$.reservedAfter")).isEqualTo(0);
        assertThat(stock.call("POST", adjustments, 200, staff, delivery, key).at("$")).isEqualTo(receipt.at("$"));
        stock.call("POST", adjustments, 409, staff, Map.of("delta", 9, "reason", "Delivery"), key);
        stock.call("POST", adjustments, 400, staff, delivery);
        stock.call("POST", adjustments, 400, staff, Map.of("delta", 1.5, "reason", "Delivery"), UUID.randomUUID());
        assertThat(stock.call("PUT", STOCK, 200, staff, binding).at("$.onHand")).isEqualTo(10);
        assertThat(stock.call("GET", AVAILABLE, 200, null, null).at("$")).isEqualTo(Map.of("sku", SKU, "available", 10));
    }

    private void verifyHolds(Api stock, String staff, String order) throws Exception {
        Hold first = hold(stock, order, "ORDER-COMMIT", 3);
        assertAvailable(stock, 7);
        assertThat(stock.call("POST", RESERVATIONS, 200, order, first.body(), first.id()).at("$.id"))
                .isEqualTo(first.id().toString());
        stock.call("POST", RESERVATIONS, 409, order, orderBody("OTHER", 3), first.id());
        stock.call("POST", RESERVATIONS, 403, staff, first.body(), first.id());
        stock.call("POST", STOCK + "/adjustments", 409, staff, Map.of("delta", -8, "reason", "Delivery"),
                UUID.randomUUID());
        stock.call("GET", first.path(), 401, null, null);
        assertThat(stock.call("GET", first.path(), 200, order, null).at("$.status")).isEqualTo("ACTIVE");
        twice(stock, order, first.path() + "/commit", "COMMITTED");
        stock.call("PUT", first.path() + "/release", 409, order, null);

        Hold second = hold(stock, order, "ORDER-RELEASE", 2);
        twice(stock, order, second.path() + "/release", "RELEASED");
        stock.call("PUT", second.path() + "/commit", 409, order, null);
        assertAvailable(stock, 7);
        stock.call("GET", RESERVATIONS + "/" + UUID.randomUUID(), 404, order, null);

        Hold timed = hold(stock, order, "ORDER-EXPIRE", 1);
        long deadline = System.nanoTime() + Duration.ofSeconds(45).toNanos();
        Object state;
        do {
            state = stock.call("GET", timed.path(), 200, order, null).at("$.status");
            if ("EXPIRED".equals(state)) {
                break;
            }
            Thread.sleep(250);
        } while (System.nanoTime() < deadline);
        assertThat(state).as("Scheduled worker expired the hold").isEqualTo("EXPIRED");
        stock.call("PUT", timed.path() + "/commit", 409, order, null);
        assertAvailable(stock, 7);

        String history = STOCK + "/movements";
        var ledger = stock.call("GET", history, 200, staff, null);
        assertThat(ledger.at("$[*].type")).isEqualTo(
                List.of("EXPIRE", "RESERVE", "RELEASE", "RESERVE", "COMMIT", "RESERVE", "ADJUST"));
        assertThat(ledger.at("$[0].onHandAfter")).isEqualTo(7);
        assertThat(ledger.at("$[0].reservedAfter")).isEqualTo(0);
        assertThat(ledger.at("$[6].subject")).isEqualTo("warehouse");
        assertThat(stock.call("GET", history + "?page=0&size=1", 200, staff, null).at("$"))
                .isEqualTo(List.of(ledger.at("$[0]")));
        stock.call("GET", history + "?size=101", 400, staff, null);
        stock.call("GET", history, 403, order, null);
    }

    private void twice(Api api, String order, String path, String expectedState) throws Exception {
        for (int attempt = 0; attempt < 2; attempt++) {
            assertThat(api.call("PUT", path, 200, order, null).at("$.status")).isEqualTo(expectedState);
        }
    }

    private void assertAvailable(Api stock, int expected) throws Exception {
        assertThat(stock.call("GET", AVAILABLE, 200, null, null).at("$.available")).isEqualTo(expected);
    }

    private Map<String, Object> orderBody(String reference, int quantity) {
        return Map.of("orderReference", reference, "items", List.of(Map.of("sku", SKU, "quantity", quantity)));
    }

    private Hold hold(Api stock, String order, String reference, int quantity) throws Exception {
        var hold = new Hold(UUID.randomUUID(), orderBody(reference, quantity));
        var response = stock.call("POST", RESERVATIONS, 200, order, hold.body(), hold.id());
        assertThat(response.at("$.status")).isEqualTo("ACTIVE");
        assertThat(response.at("$.id")).isEqualTo(hold.id().toString());
        assertThat(response.at("$.items")).isEqualTo(Map.of(SKU, quantity));
        return hold;
    }

    private record Hold(UUID id, Map<String, Object> body) {
        String path() {
            return RESERVATIONS + "/" + id;
        }
    }

    private record Reply(String body) {
        Object at(String path) {
            return JsonPath.read(body, path);
        }
    }

    private record Api(HttpClient client, String baseUrl) {
        Reply call(String method, String path, int expected, String token, Object body) throws Exception {
            return call(method, path, expected, token, body, null);
        }

        Reply call(String method, String path, int expected, String token, Object body, UUID key) throws Exception {
            var request = HttpRequest.newBuilder(URI.create(baseUrl + path)).timeout(Duration.ofSeconds(10))
                    .header("Accept", "application/json");
            if (token != null) {
                request.header("Authorization", "Bearer " + token);
            }
            if (key != null) {
                request.header("Idempotency-Key", key.toString());
            }
            var publisher = HttpRequest.BodyPublishers.noBody();
            if (body != null) {
                request.header("Content-Type", "application/json");
                publisher = HttpRequest.BodyPublishers.ofString(Configuration.defaultConfiguration()
                        .jsonProvider().toJson(body));
            }
            var response = client.send(request.method(method, publisher).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).as("%s %s: %s", method, path, response.body()).isEqualTo(expected);
            return new Reply(response.body());
        }
    }
}
