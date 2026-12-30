package com.commercehub.user;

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

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class UserHttpContractTests extends UserApiIntegrationTest {
    private static final String ADDRESSES = ME + "/addresses";
    private static final String STORE = ME + "/seller-profile";
    private static final String ADDRESS = """
            {"line1":"12 Market St","city":"Pune","countryCode":"IN"}
            """;
    private static final String SELLER = """
            {"displayName":"Market Books","description":"Bookshop"}
            """;
    private static final String AUDIENCE = "user-service";
    private static final String ISSUER = "https://contract-issuer.example";

    private static HttpServer keys;
    private static RSAKey signingKey;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void configureIssuer(DynamicPropertyRegistry config) throws Exception {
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

    private String profile(String name, String email) {
        return """
                {"fullName":"%s","email":"%s","phoneNumber":"+123456789012345"}
                """.formatted(name, email);
    }

    @Test
    void customerAddressAndSellerLifecycle() throws Exception {
        String buyer = token("http-customer", "");
        String seller = token("http-customer", "seller.profile");
        String other = token("http-neighbor", "");
        String original = profile("Customer", "HTTP-Customer@example.com");
        var created = call("POST", USERS, buyer, original, 201);
        assertThat(created.headers().firstValue("Location")).hasValue("http://127.0.0.1:" + port + ME);
        assertThat(field(created, "$.email")).isEqualTo("http-customer@example.com");
        var replay = call("POST", USERS, buyer, original, 200);
        assertThat(field(replay, "$.id")).isEqualTo(field(created, "$.id"));
        call("PUT", ME, buyer, profile("Updated Customer", "http-customer@example.com"), 200);
        assertThat(field(call("GET", ME, buyer, null, 200), "$.fullName")).isEqualTo("Updated Customer");

        var address = call("POST", ADDRESSES, buyer, ADDRESS, 201);
        String item = ADDRESSES + "/" + field(address, "$.id");
        assertThat(field(call("GET", ADDRESSES, buyer, null, 200), "$[0].city")).isEqualTo("Pune");
        call("PUT", item, buyer, ADDRESS.replace("Pune", "Delhi"), 200);
        assertThat(field(call("GET", item, buyer, null, 200), "$.city")).isEqualTo("Delhi");
        call("POST", USERS, other, profile("Neighbor", "http-neighbor@example.com"), 201);
        call("GET", item, other, null, 404);
        call("DELETE", item, buyer, null, 204);
        call("GET", item, buyer, null, 404);

        call("POST", STORE, buyer, SELLER, 403);
        call("POST", STORE, seller, SELLER, 201);
        call("POST", STORE, seller, SELLER, 409);
        call("PUT", STORE, seller, SELLER.replace("Market", "City"), 200);
        assertThat(field(call("GET", STORE, seller, null, 200), "$.displayName")).isEqualTo("City Books");
        call("DELETE", STORE, seller, null, 204);
        call("GET", STORE, seller, null, 404);

        call("POST", STORE, seller, SELLER, 201);
        call("POST", ADDRESSES, buyer, ADDRESS, 201);
        call("DELETE", ME, buyer, null, 204);
        call("GET", ME, buyer, null, 404);
        call("GET", STORE, seller, null, 404);
        call("GET", ADDRESSES, buyer, null, 404);
    }

    @Test
    void staffLifecycleAndSearch() throws Exception {
        String owner = token("http-staff-target", "");
        String admin = token("http-admin", "users.admin");
        String email = "http-staff-target@example.com";
        var user = call("POST", USERS, owner, profile("Review Target", email), 201);
        String item = USERS + "/" + field(user, "$.id");
        call("GET", item, owner, null, 403);
        call("PUT", item, owner, profile("Forbidden", email), 403);
        call("PATCH", item + "/status", owner, "{\"status\":\"ACTIVE\"}", 403);
        call("DELETE", item, owner, null, 403);
        assertThat(field(call("GET", item, admin, null, 200), "$.email")).isEqualTo(email);
        call("PUT", item, admin, profile("Review Edited", email), 200);
        call("PATCH", item + "/status", admin, "{\"status\":\"SUSPENDED\"}", 200);
        assertThat(field(call("GET", item, admin, null, 200), "$.status")).isEqualTo("SUSPENDED");
        String query = USERS + "?page=0&size=1&sortBy=id&direction=ASC&name=Edited&email=http-staff-target&status=SUSPENDED";
        var match = call("GET", query, admin, null, 200);
        assertThat(field(match, "$.content[0].fullName")).isEqualTo("Review Edited");
        assertThat(field(match, "$.totalElements")).isEqualTo("1");
        call("DELETE", item, admin, null, 204);
        call("GET", item, admin, null, 404);
        assertThat(field(call("GET", query, admin, null, 200), "$.totalElements")).isEqualTo("0");
    }

    @Test
    void rejectsInvalidInputsAndBearerTokens() throws Exception {
        String admin = token("http-input-admin", "users.admin");
        call("GET", ME, null, null, 401);
        call("GET", ME, "invalid", null, 401);
        Instant future = Instant.now().plusSeconds(600);
        call("GET", ME, sign("subject", "", ISSUER, "wrong-api", future, signingKey), null, 401);
        call("GET", ME, sign("subject", "", "https://other.example", AUDIENCE, future, signingKey), null, 401);
        call("GET", ME, sign("subject", "", ISSUER, AUDIENCE, Instant.now().minusSeconds(600), signingKey), null, 401);
        RSAKey other = new RSAKeyGenerator(2048).generate();
        call("GET", ME, sign("subject", "", ISSUER, AUDIENCE, future, other), null, 401);
        for (String query : new String[]{"page=-1", "size=101", "sortBy=password", "direction=invalid"}) {
            call("GET", USERS + "?" + query, admin, null, 400);
        }
        call("POST", USERS, token("http-invalid", ""), profile("Reader", "invalid"), 400);
        call("PATCH", USERS + "/1/status", admin, "{\"status\":\"UNKNOWN\"}", 400);
        call("PUT", USERS + "/1", admin, "{", 400);
    }
}
