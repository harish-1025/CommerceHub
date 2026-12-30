package com.commercehub.inventory;

import com.commercehub.inventory.service.ReservationService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@SpringBootTest(properties = {
        "spring.security.oauth2.resourceserver.jwt.issuer-uri=https://issuer.example",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=https://issuer.example/keys",
        "spring.security.oauth2.resourceserver.jwt.audiences=inventory-service",
        "inventory.expiry-enabled=false"
})
@AutoConfigureMockMvc
class InventoryIntegrationTests {
    private static final String STOCK = "/api/v1/inventory/stock/";
    private static final String AVAILABILITY = "/api/v1/inventory/availability/";
    private static final String RESERVATIONS = "/internal/v1/reservations";
    private static final String KEY = "Idempotency-Key";

    @Container
    static final PostgreSQLContainer database = new PostgreSQLContainer("postgres:17");

    static HttpServer catalog;
    @Autowired MockMvc api;
    @Autowired JdbcTemplate sql;
    @Autowired ReservationService reservations;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) throws Exception {
        registry.add("spring.datasource.url", database::getJdbcUrl);
        registry.add("spring.datasource.username", database::getUsername);
        registry.add("spring.datasource.password", database::getPassword);
        catalog = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        catalog.createContext("/api/v1/products/", exchange -> {
            try (exchange) {
                String path = exchange.getRequestURI().getPath();
                int code = path.endsWith("/42") ? 200 : path.endsWith("/99") ? 503 : 404;
                byte[] body = "{\"id\":42,\"sku\":\"GUIDE\",\"status\":\"PUBLISHED\"}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(code, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        catalog.start();
        registry.add("inventory.catalog-url", () -> "http://127.0.0.1:" + catalog.getAddress().getPort());
    }

    @AfterAll
    static void stopCatalog() {
        if (catalog != null) {
            catalog.stop(0);
        }
    }

    private RequestPostProcessor actor(String scope) {
        return jwt().jwt(t -> t.issuer("https://issuer.example").subject(scope))
                .authorities(new SimpleGrantedAuthority("SCOPE_" + scope));
    }

    @Test
    void verifiedSetupAdjustmentsAndAccessControl() throws Exception {
        String item = STOCK + "GUIDE";
        String setup = "{\"productId\":42}";
        api.perform(put(item).contentType(APPLICATION_JSON).content(setup)).andExpect(status().isUnauthorized());
        api.perform(put(item).with(actor("catalog.write")).contentType(APPLICATION_JSON).content(setup))
                .andExpect(status().isForbidden());
        api.perform(put(STOCK + "WRONG").with(actor("inventory.adjust")).contentType(APPLICATION_JSON).content(setup))
                .andExpect(status().isConflict());
        api.perform(put(item).with(actor("inventory.adjust")).contentType(APPLICATION_JSON).content("{\"productId\":99}"))
                .andExpect(status().isServiceUnavailable());
        api.perform(put(item).with(actor("inventory.adjust")).contentType(APPLICATION_JSON).content("{\"productId\":77}"))
                .andExpect(status().isNotFound());
        api.perform(get(AVAILABILITY + "GUIDE")).andExpect(status().isNotFound());
        api.perform(put(item).with(actor("inventory.adjust")).contentType(APPLICATION_JSON).content(setup))
                .andExpect(status().isOk()).andExpect(jsonPath("$.available").value(0));

        UUID key = UUID.randomUUID();
        assertThat(race(() -> adjust("GUIDE", key, 10), () -> adjust("GUIDE", key, 10))).containsOnly(200);
        assertThat(adjust("GUIDE", key, 11)).isEqualTo(409);
        assertThat(adjust("GUIDE", UUID.randomUUID(), -11)).isEqualTo(409);
        assertThat(adjust("GUIDE", UUID.randomUUID(), 0)).isEqualTo(400);
        api.perform(put(item).with(actor("inventory.adjust")).contentType(APPLICATION_JSON).content(setup))
                .andExpect(status().isOk()).andExpect(jsonPath("$.onHand").value(10));
        api.perform(get(item + "/movements").with(actor("inventory.adjust")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].reason").value("delivery"));
        api.perform(get(AVAILABILITY + "GUIDE")).andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(10)).andExpect(jsonPath("$.onHand").doesNotExist());
        api.perform(post(RESERVATIONS).with(actor("inventory.adjust")).header(KEY, key)
                        .contentType(APPLICATION_JSON).content(request("unauthorized", "GUIDE", 1)))
                .andExpect(status().isForbidden());
    }

    @Test
    void onlyOneBuyerCanReserveAndCommitTheLastUnit() throws Exception {
        seed("LAST", 101, 1);
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        var results = race(() -> reserve(a, request("last-a", "LAST", 1)),
                () -> reserve(b, request("last-b", "LAST", 1)));
        assertThat(results).containsExactlyInAnyOrder(200, 409);
        UUID winner = results.getFirst() == 200 ? a : b;
        balance("LAST", 1, 1);
        assertThat(adjust("LAST", UUID.randomUUID(), -1)).isEqualTo(409);
        assertThat(finish(winner, "commit")).isEqualTo(200);
        assertThat(finish(winner, "commit")).isEqualTo(200);
        assertThat(finish(winner, "release")).isEqualTo(409);
        balance("LAST", 0, 0);
        assertThat(movementCount("LAST")).isEqualTo(2);
    }

    @Test
    void multiItemRollbackRetryAndCanonicalIdempotency() throws Exception {
        seed("MULTI-A", 102, 3);
        seed("MULTI-B", 103, 0);
        UUID key = UUID.randomUUID();
        String body = """
                {"orderReference":"multi","items":[{"sku":"MULTI-A","quantity":2},{"sku":"MULTI-B","quantity":1}]}
                """;
        assertThat(reserve(key, body)).isEqualTo(409);
        balance("MULTI-A", 3, 0);
        assertThat(movementCount("MULTI-A")).isZero();
        api.perform(get(RESERVATIONS + "/" + key).with(actor("inventory.reserve"))).andExpect(status().isNotFound());
        assertThat(adjust("MULTI-B", UUID.randomUUID(), 1)).isEqualTo(200);
        String reordered = """
                {"orderReference":"multi","items":[{"sku":"MULTI-B","quantity":1},{"sku":"MULTI-A","quantity":2}]}
                """;
        assertThat(race(() -> reserve(key, body), () -> reserve(key, reordered))).containsOnly(200);
        balance("MULTI-A", 3, 2);
        balance("MULTI-B", 1, 1);
        api.perform(get(RESERVATIONS + "/" + key).with(actor("inventory.reserve")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"));
        assertThat(reserve(key, request("multi", "MULTI-A", 1))).isEqualTo(409);
        assertThat(reserve(UUID.randomUUID(), body)).isEqualTo(409);
        assertThat(finish(key, "release")).isEqualTo(200);
        assertThat(finish(key, "release")).isEqualTo(200);
        balance("MULTI-A", 3, 0);
        balance("MULTI-B", 1, 0);
        assertThat(movementCount("MULTI-A")).isEqualTo(2);
    }

    @Test
    void expiryAndCommitRaceHasOnlyOneStockEffect() throws Exception {
        seed("TIMED", 104, 1);
        UUID key = UUID.randomUUID();
        assertThat(reserve(key, request("expiring", "TIMED", 1))).isEqualTo(200);
        sql.update("update reservations set expires_at = now() - interval '1 second' where id = ?", key);
        var result = race(() -> finish(key, "commit"), () -> reservations.expireNext() ? 1 : 0);
        assertThat(result.getFirst()).isEqualTo(409);
        api.perform(get(RESERVATIONS + "/" + key).with(actor("inventory.reserve")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("EXPIRED"));
        assertThat(reservations.expireNext()).isFalse();
        balance("TIMED", 1, 0);
        assertThat(movementCount("TIMED")).isEqualTo(2);
    }

    @Test
    void expiryWorkerReleasesDueUnitsAndLeavesLiveHoldsAlone() throws Exception {
        seed("SWEEP", 105, 5);
        UUID due = UUID.randomUUID();
        UUID live = UUID.randomUUID();
        assertThat(reserve(due, request("sweep-due", "SWEEP", 2))).isEqualTo(200);
        assertThat(reserve(live, request("sweep-live", "SWEEP", 1))).isEqualTo(200);
        sql.update("update reservations set expires_at = now() - interval '1 second' where id = ?", due);
        assertThat(reservations.expireNext()).isTrue();
        assertThat(reservations.expireNext()).isFalse();
        balance("SWEEP", 5, 1);
        api.perform(get(RESERVATIONS + "/" + live).with(actor("inventory.reserve")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"));
        var transitions = race(() -> finish(live, "commit"), () -> finish(live, "release"));
        assertThat(transitions).containsExactlyInAnyOrder(200, 409);
        balance("SWEEP", transitions.getFirst() == 200 ? 4 : 5, 0);
        assertThat(movementCount("SWEEP")).isEqualTo(4);
    }

    @Test
    void rejectsFractionalDuplicateAndMissingQuantitiesBeforeReservingStock() throws Exception {
        seed("WHOLE", 106, 3);
        String valid = request("whole-only", "WHOLE", 1);
        assertThat(reserve(UUID.randomUUID(), valid.replace("\"quantity\":1", "\"quantity\":1.9"))).isEqualTo(400);
        assertThat(reserve(UUID.randomUUID(), valid.replace("\"quantity\":1", "\"quantity\":0"))).isEqualTo(400);
        assertThat(reserve(UUID.randomUUID(), valid.replace(",\"quantity\":1", ""))).isEqualTo(400);
        assertThat(reserve(UUID.randomUUID(), valid.replace("]", ",{\"sku\":\"WHOLE\",\"quantity\":1}]")))
                .isEqualTo(400);
        api.perform(post(RESERVATIONS).with(actor("inventory.reserve")).contentType(APPLICATION_JSON).content(valid))
                .andExpect(status().isBadRequest());
        balance("WHOLE", 3, 0);
        assertThat(movementCount("WHOLE")).isZero();
    }

    private void seed(String sku, long productId, int quantity) {
        sql.update("insert into stock_balance(sku, product_id, on_hand, reserved) values (?, ?, ?, 0)",
                sku, productId, quantity);
    }

    private void balance(String sku, long onHand, long reserved) {
        assertThat(sql.queryForObject("select on_hand from stock_balance where sku = ?", Long.class, sku))
                .isEqualTo(onHand);
        assertThat(sql.queryForObject("select reserved from stock_balance where sku = ?", Long.class, sku))
                .isEqualTo(reserved);
    }

    private int movementCount(String sku) {
        return sql.queryForObject("select count(*) from stock_movements where sku = ?", Integer.class, sku);
    }

    private String request(String order, String sku, int quantity) {
        return """
                {"orderReference":"%s","items":[{"sku":"%s","quantity":%d}]}
                """.formatted(order, sku, quantity);
    }

    private int adjust(String sku, UUID key, int delta) throws Exception {
        return api.perform(post(STOCK + sku + "/adjustments").with(actor("inventory.adjust")).header(KEY, key)
                        .contentType(APPLICATION_JSON).content("{\"delta\":" + delta + ",\"reason\":\"delivery\"}"))
                .andReturn().getResponse().getStatus();
    }

    private int reserve(UUID key, String body) throws Exception {
        return api.perform(post(RESERVATIONS).with(actor("inventory.reserve")).header(KEY, key)
                        .contentType(APPLICATION_JSON).content(body))
                .andReturn().getResponse().getStatus();
    }

    private int finish(UUID key, String action) throws Exception {
        return api.perform(put(RESERVATIONS + "/" + key + "/" + action).with(actor("inventory.reserve")))
                .andReturn().getResponse().getStatus();
    }

    private List<Integer> race(Callable<Integer> first, Callable<Integer> second) throws Exception {
        var start = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return first.call();
            });
            var b = pool.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return second.call();
            });
            return List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));
        }
    }
}
