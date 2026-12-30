package com.commercehub.product;

import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ProductHttpContractTests {
    private static final String SELLER = "/api/v1/seller/products";
    private static final String PUBLIC = "/api/v1/products";
    private static final String CATEGORIES = "/api/v1/categories";
    private static final String AUDIENCE = "product-service";

    @Container
    static final PostgreSQLContainer database = new PostgreSQLContainer("postgres:17");

    private static final String ISSUER = "https://contract-issuer.example";

    private static HttpServer keys;
    private static RSAKey signingKey;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void configureIssuer(DynamicPropertyRegistry config) throws Exception {
        config.add("spring.datasource.url", database::getJdbcUrl);
        config.add("spring.datasource.username", database::getUsername);
        config.add("spring.datasource.password", database::getPassword);
        signingKey = new RSAKeyGenerator(2048).keyID("contract-test").generate();
        keys = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        byte[] publicKeys = new JWKSet(signingKey.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
        keys.createContext("/keys", exchange -> {
            try (exchange) {
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, publicKeys.length);
                exchange.getResponseBody().write(publicKeys);
            }
        });
        keys.start();
        config.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> ISSUER);
        config.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri",
                () -> "http://127.0.0.1:" + keys.getAddress().getPort() + "/keys");
        config.add("spring.security.oauth2.resourceserver.jwt.audiences", () -> AUDIENCE);
    }

    @AfterAll
    static void stopIssuer() {
        if (keys != null) {
            keys.stop(0);
        }
    }

    private String token(String subject, String scope) throws Exception {
        return sign(subject, scope, ISSUER, AUDIENCE, Instant.now().plusSeconds(600), signingKey);
    }

    private String sign(String subject, String scope, String issuer, String audience,
                        Instant expiry, RSAKey key) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder().issuer(issuer).subject(subject)
                .audience(audience).expirationTime(Date.from(expiry)).claim("scope", scope).build();
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("contract-test").build(), claims);
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    private HttpResponse<String> call(String method, String path, String token, String body, int expected)
            throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(20));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (body != null) {
            request.header("Content-Type", "application/json");
        }
        request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body));
        var response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as("%s %s: %s", method, path, response.body()).isEqualTo(expected);
        return response;
    }

    private String field(HttpResponse<String> response, String path) {
        Object value = JsonPath.read(response.body(), path);
        return String.valueOf(value);
    }

    private String details(String name, String price, String category) {
        String assignment = category == null ? "" : ",\"category\":\"" + category + "\"";
        return """
                {"name":"%s","price":%s,"currency":"USD"%s}
                """.formatted(name, price, assignment);
    }

    private String draft(String sku, String productDetails) {
        return """
                {"sku":"%s","details":%s}
                """.formatted(sku, productDetails);
    }

    @Test
    void sellerToStorefront() throws Exception {
        String alice = token("alice", "catalog.write");
        String bob = token("bob", "catalog.write");
        String editor = token("editor", "catalog.categories.write");
        String books = "{\"slug\":\"field-books\",\"name\":\"Field Books\"}";

        call("POST", CATEGORIES, alice, books, 403);
        call("POST", CATEGORIES, editor, books, 201);
        call("POST", CATEGORIES, editor, books, 409);
        assertThat(field(call("GET", CATEGORIES, null, null, 200), "$.items[0].slug")).isEqualTo("field-books");

        String input = draft("HTTP-GUIDE", details("Trail Guide", "19.95", "field-books"));
        var created = call("POST", SELLER, alice, input, 201);
        String id = field(created, "$.id");
        String item = SELLER + "/" + id;
        String storefront = PUBLIC + "/" + id;
        assertThat(created.headers().firstValue("Location")).hasValue("http://127.0.0.1:" + port + item);
        assertThat(field(created, "$.status")).isEqualTo("DRAFT");
        assertThat(field(call("GET", item, alice, null, 200), "$.sku")).isEqualTo("HTTP-GUIDE");
        call("GET", storefront, null, null, 404);
        call("GET", item, bob, null, 404);
        call("PUT", item, bob, details("Other", "1.00", null), 404);
        call("PUT", item + "/publication", bob, null, 404);
        call("POST", SELLER, bob, input, 409);
        String revised = details("Trail Handbook", "21.50", "field-books");
        call("PUT", item, alice, revised, 200);
        call("POST", SELLER, alice, draft("HTTP-DRAFT", revised), 201);
        String search = PUBLIC + "?name=tRAIL&category=field-books&page=0&size=1";
        assertThat(field(call("GET", search, null, null, 200), "$.totalItems")).isEqualTo("0");

        call("PUT", item + "/publication", alice, null, 200);
        call("PUT", item + "/publication", alice, null, 200);
        var visible = call("GET", storefront, null, null, 200);
        assertThat(field(visible, "$.status")).isEqualTo("PUBLISHED");
        assertThat(field(visible, "$.name")).isEqualTo("Trail Handbook");
        assertThat(new java.math.BigDecimal(field(visible, "$.price"))).isEqualByComparingTo("21.50");
        assertThat(field(visible, "$.currency")).isEqualTo("USD");
        var page = call("GET", search, null, null, 200);
        assertThat(field(page, "$.totalItems")).isEqualTo("1");
        assertThat(field(page, "$.items[0].id")).isEqualTo(id);
        call("PUT", item, alice, details("Trail Handbook", "22.00", "absent-category"), 404);
        assertThat(field(call("GET", storefront, null, null, 200), "$.category.slug")).isEqualTo("field-books");
        call("PUT", item, alice, details("Trail Handbook", "22.00", null), 200);
        assertThat(field(call("GET", search, null, null, 200), "$.totalItems")).isEqualTo("0");
        assertThat(new java.math.BigDecimal(field(call("GET", storefront, null, null, 200), "$.price")))
                .isEqualByComparingTo("22.00");
    }

    @Test
    void rejectsInvalidHttpRequests() throws Exception {
        String alice = token("price-editor", "catalog.write");
        String payload = draft("HTTP-INVALID", details("Guide", "19.95", null));
        call("POST", SELLER, null, payload, 401);
        call("POST", SELLER, token("viewer", "seller.profile"), payload, 403);
        call("POST", SELLER, sign("alice", "catalog.write", ISSUER, "user-service",
                Instant.now().plusSeconds(600), signingKey), payload, 401);
        call("POST", SELLER, sign("alice", "catalog.write", ISSUER, AUDIENCE,
                Instant.now().minusSeconds(600), signingKey), payload, 401);
        call("POST", SELLER, alice, payload.replace("USD", "JPY"), 400);
        call("POST", SELLER, alice, payload.replace("HTTP-INVALID", "bad sku"), 400);
        call("POST", SELLER, alice, "{", 400);
        call("GET", "/error", alice, null, 403);
        call("GET", PUBLIC + "?size=101", null, null, 400);
        call("GET", CATEGORIES + "?page=-1", null, null, 400);
        call("GET", PUBLIC + "/invalid-id", null, null, 400);
    }
}
