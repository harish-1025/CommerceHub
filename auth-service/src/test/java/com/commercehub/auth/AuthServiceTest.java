package com.commercehub.auth;

import java.util.Map;

import com.commercehub.auth.repository.AccountRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoders;

import static com.commercehub.auth.OAuthTestClient.*;
import static org.assertj.core.api.Assertions.assertThat;

class AuthServiceTest extends AuthServerFixture {

    @Autowired AccountRepository accounts;
    @Autowired PasswordEncoder passwords;
    @Autowired JdbcClient jdbc;

    private final OAuthTestClient client = new OAuthTestClient();

    @Test
    void registrationNormalizesEmailHashesPasswordAndRejectsDuplicateAndRoleInput() throws Exception {
        var account = body(client.register(" Customer@example.org "), 201);
        assertThat(account.has("password")).isFalse();
        var stored = accounts.findByEmail("customer@example.org").orElseThrow();
        assertThat(passwords.matches(PASSWORD, stored.passwordHash())).isTrue();
        assertThat(client.register("CUSTOMER@example.org").statusCode()).isEqualTo(409);
        String url = ISSUER + "/api/v1/auth/accounts";
        assertThat(client.json("POST", url, JSON.writeValueAsString(Map.of(
                "email", "other@example.org", "password", PASSWORD, "role", "STAFF")), null).statusCode()).isEqualTo(400);
        assertThat(client.json("POST", url, JSON.writeValueAsString(Map.of(
                "email", "other@example.org", "password", "é".repeat(37))), null).statusCode()).isEqualTo(400);
    }

    @Test
    void tokensCarryStableIdentityAndRotateAndRevokeRefreshTokens() throws Exception {
        String email = "rotate@example.org";
        String id = body(client.register(email), 201).get("id").asString();
        var tokens = body(client.signIn(email, USER_CLIENT, "openid users.self"), 200);
        var jwt = JwtDecoders.fromIssuerLocation(ISSUER).decode(tokens.get("access_token").asString());
        assertThat(jwt.getSubject()).isEqualTo(id);
        assertThat(jwt.getAudience()).containsExactly("user-service");
        assertThat(tokens.has("id_token")).isTrue();

        String secret = basic(USER_CLIENT, USER_SECRET);
        String original = tokens.get("refresh_token").asString();
        var refresh = Map.of("grant_type", "refresh_token", "refresh_token", original);
        var replacement = body(client.postForm("/oauth2/token", refresh, secret), 200).get("refresh_token").asString();
        assertThat(replacement).isNotEqualTo(original);
        assertThat(body(client.postForm("/oauth2/token", refresh, secret), 400).get("error").asString())
                .isEqualTo("invalid_grant");
        assertThat(client.postForm("/oauth2/revoke", Map.of("token", replacement), secret).statusCode()).isEqualTo(200);
        assertThat(client.postForm("/oauth2/token", Map.of("grant_type", "refresh_token", "refresh_token", replacement),
                secret).statusCode()).isEqualTo(400);
    }

    @Test
    void customerCannotMintStaffTokenAndDemotionAppliesAtRefresh() throws Exception {
        String email = "permissions@example.org";
        body(client.register(email), 201);
        assertThat(body(client.signIn(email, USER_CLIENT, "users.admin"), 400).get("error").asString())
                .isEqualTo("invalid_scope");
        jdbc.sql("UPDATE accounts SET role = 'STAFF' WHERE email = ?").param(email).update();
        String refresh = body(client.signIn(email, USER_CLIENT, "users.admin"), 200).get("refresh_token").asString();
        jdbc.sql("UPDATE accounts SET role = 'CUSTOMER' WHERE email = ?").param(email).update();
        assertThat(body(client.postForm("/oauth2/token", Map.of("grant_type", "refresh_token", "refresh_token", refresh),
                basic(USER_CLIENT, USER_SECRET)), 400).get("error").asString()).isEqualTo("invalid_scope");
    }

    @Test
    void sellerAndStaffGetDistinctProductPermissionsAndServiceAudiences() throws Exception {
        String email = "seller@example.org";
        body(client.register(email), 201);
        jdbc.sql("UPDATE accounts SET role = 'SELLER' WHERE email = ?").param(email).update();

        String productClient = "commercehub-web-product-service";
        var tokens = body(client.signIn(email, productClient, PRODUCT_SECRET, "catalog.write"), 200);
        var decoder = JwtDecoders.fromIssuerLocation(ISSUER);
        assertThat(decoder.decode(tokens.get("access_token").asString()).getAudience()).containsExactly("product-service");
        assertThat(body(client.signIn(email, productClient, PRODUCT_SECRET, "catalog.categories.write"), 400)
                .get("error").asString()).isEqualTo("invalid_scope");

        jdbc.sql("UPDATE accounts SET role = 'STAFF' WHERE email = ?").param(email).update();
        tokens = body(client.signIn(email, "commercehub-web-inventory-service", INVENTORY_SECRET, "inventory.adjust"), 200);
        assertThat(decoder.decode(tokens.get("access_token").asString()).getAudience()).containsExactly("inventory-service");
    }

    @Test
    void orderCanRequestOnlyReservationScopeForInventory() throws Exception {
        String credentials = basic("commercehub-order", ORDER_SECRET);
        var tokens = body(client.postForm("/oauth2/token",
                Map.of("grant_type", "client_credentials", "scope", "inventory.reserve"), credentials), 200);
        var jwt = JwtDecoders.fromIssuerLocation(ISSUER).decode(tokens.get("access_token").asString());
        assertThat(jwt.getAudience()).containsExactly("inventory-service");
        assertThat(jwt.getSubject()).isEqualTo("commercehub-order");
        assertThat(tokens.has("refresh_token")).isFalse();
        assertThat(client.postForm("/oauth2/token", Map.of("grant_type", "client_credentials", "scope", "inventory.adjust"),
                credentials).statusCode()).isEqualTo(400);
    }
}
