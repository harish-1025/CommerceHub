package com.commercehub.auth;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

import static com.commercehub.auth.OAuthTestClient.*;
import static org.assertj.core.api.Assertions.assertThat;

class AuthEndpointTest extends AuthServerFixture {

    private final OAuthTestClient browser = new OAuthTestClient();

    @Test
    void recipientEmailIsRestrictedToTheNotificationMachineClient() throws Exception {
        String email = "notification-recipient@example.org";
        var account = body(browser.register(email), 201);
        String path = ISSUER + "/internal/v1/notification-recipients/" + account.required("id").asString();
        var api = new OAuthTestClient();
        assertThat(api.json("GET", path, null, null).statusCode()).isEqualTo(401);
        var shopper = body(browser.signIn(email, USER_CLIENT, "users.self"), 200).required("access_token").asString();
        assertThat(api.json("GET", path, null, shopper).statusCode()).isEqualTo(401);
        var token = body(api.postForm("/oauth2/token", Map.of("grant_type", "client_credentials",
                "scope", "accounts.notification-recipient"), basic("commercehub-notification", NOTIFICATION_SECRET)), 200)
                .required("access_token").asString();
        assertThat(body(api.json("GET", path, null, token), 200).required("email").asString()).isEqualTo(email);
        assertThat(api.json("GET", ISSUER + "/internal/v1/notification-recipients/" + java.util.UUID.randomUUID(),
                null, token).statusCode()).isEqualTo(404);
    }

    @Test
    void discoveryListsTheImplementedEndpointsAndPublishesOnlyPublicKeys() throws Exception {
        var oauth = getJson("/.well-known/oauth-authorization-server");
        var oidc = getJson("/.well-known/openid-configuration");
        var common = Map.of("authorization_endpoint", "/oauth2/authorize", "token_endpoint", "/oauth2/token",
                "revocation_endpoint", "/oauth2/revoke", "introspection_endpoint", "/oauth2/introspect",
                "jwks_uri", "/oauth2/jwks");
        for (var metadata : List.of(oauth, oidc)) {
            assertThat(metadata.path("issuer").asString()).isEqualTo(ISSUER);
            common.forEach((field, path) -> assertThat(metadata.path(field).asString()).isEqualTo(ISSUER + path));
        }
        assertThat(oidc.path("end_session_endpoint").asString()).isEqualTo(ISSUER + "/connect/logout");
        assertThat(oidc.path("userinfo_endpoint").asString()).isEqualTo(ISSUER + "/userinfo");
        // A newly advertised endpoint must gain a contract test and a UTD entry.
        var advertised = new HashSet<String>();
        for (var metadata : List.of(oauth, oidc)) {
            metadata.propertyNames().stream().filter(name -> name.endsWith("_endpoint")).forEach(advertised::add);
        }
        assertThat(advertised).isEqualTo(Set.of("authorization_endpoint", "token_endpoint", "introspection_endpoint",
                "revocation_endpoint", "userinfo_endpoint", "end_session_endpoint"));
        var keys = getJson("/oauth2/jwks").path("keys");
        assertThat(keys.size()).isPositive();
        for (var key : keys) {
            assertThat(key.path("kty").asString()).isEqualTo("RSA");
            assertThat(key.path("kid").asString()).isNotBlank();
            assertThat(key.propertyNames()).contains("n", "e").doesNotContain("d", "p", "q", "dp", "dq", "qi", "oth");
        }
    }

    @Test
    void registrationValidatesFieldsAndMediaType() throws Exception {
        String url = ISSUER + "/api/v1/auth/accounts";
        for (var request : List.of(Map.of("email", "invalid", "password", PASSWORD),
                Map.of("email", "valid@example.org", "password", "short"), Map.of("password", PASSWORD))) {
            assertThat(browser.json("POST", url, JSON.writeValueAsString(request), null).statusCode()).isEqualTo(400);
        }
        assertThat(browser.postForm("/api/v1/auth/accounts", Map.of("email", "valid@example.org", "password", PASSWORD),
                null).statusCode()).isEqualTo(415);
    }

    @Test
    void loginAndLocalLogoutEnforceCsrfAndEndTheBrowserSession() throws Exception {
        String email = "session@example.org";
        body(browser.register(email), 201);
        var login = browser.getHtml(ISSUER + "/login");
        assertThat(login.statusCode()).isEqualTo(200);
        assertThat(browser.postForm("/login", Map.of("username", email, "password", PASSWORD), null).statusCode())
                .isEqualTo(403);
        var rejected = browser.postForm("/login", Map.of("username", email, "password", "incorrect-password",
                "_csrf", csrf(login.body())), null);
        assertThat(browser.location(rejected).toString()).isEqualTo(ISSUER + "/login?error");

        body(browser.signIn(email, USER_CLIENT, "users.self"), 200);
        var logout = browser.getHtml(ISSUER + "/logout");
        assertThat(logout.statusCode()).isEqualTo(200);
        assertThat(browser.postForm("/logout", Map.of(), null).statusCode()).isEqualTo(403);
        var ended = browser.postForm("/logout", Map.of("_csrf", csrf(logout.body())), null);
        assertThat(browser.location(ended).toString()).isEqualTo(ISSUER + "/login?logout");
        assertLoginRequired();
    }

    @Test
    void authorizationCodeRequiresItsVerifierAndCanBeExchangedOnce() throws Exception {
        String email = "code@example.org";
        body(browser.register(email), 201);
        var first = browser.authorize(email, USER_CLIENT, "openid users.self", false);
        var mismatch = new OAuthTestClient.AuthorizationCode(first.value(), "x".repeat(43));
        var rejected = browser.exchange(mismatch, USER_CLIENT, USER_SECRET);
        assertThat(body(rejected, 400).path("error").asString()).isEqualTo("invalid_grant");

        var second = browser.authorize(email, USER_CLIENT, "openid users.self", true);
        body(browser.exchange(second, USER_CLIENT, USER_SECRET), 200);
        var repeated = browser.exchange(second, USER_CLIENT, USER_SECRET);
        assertThat(body(repeated, 400).path("error").asString()).isEqualTo("invalid_grant");
    }

    @Test
    void protectedClientEndpointsRequireCredentials() throws Exception {
        String wrong = basic("commercehub-order", "incorrect-test-secret");
        for (String route : List.of("/oauth2/token", "/oauth2/introspect", "/oauth2/revoke")) {
            var response = browser.postForm(route, Map.of("grant_type", "client_credentials", "token", "unknown"), wrong);
            assertThat(body(response, 401).path("error").asString()).isEqualTo("invalid_client");
        }
    }

    @Test
    void introspectionReflectsRevocationAndUnknownTokens() throws Exception {
        String credentials = basic("commercehub-order", ORDER_SECRET);
        var tokens = body(browser.postForm("/oauth2/token", Map.of("grant_type", "client_credentials",
                "scope", "inventory.reserve"), credentials), 200);
        var form = Map.of("token", tokens.get("access_token").asString());
        var active = body(browser.postForm("/oauth2/introspect", form, credentials), 200);
        assertThat(active.path("active").asBoolean()).isTrue();
        assertThat(active.path("client_id").asString()).isEqualTo("commercehub-order");
        assertThat(active.path("scope").asString()).isEqualTo("inventory.reserve");

        for (int call = 0; call < 2; call++) {
            assertThat(browser.postForm("/oauth2/revoke", form, credentials).statusCode()).isEqualTo(200);
        }
        for (var input : List.of(form, Map.of("token", "unknown-test-token"))) {
            var inactive = body(browser.postForm("/oauth2/introspect", input, credentials), 200);
            assertThat(inactive.path("active").asBoolean()).isFalse();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "POST"})
    void userInfoRequiresAnOpenIdAccessToken(String method) throws Exception {
        String email = "userinfo-" + method.toLowerCase(java.util.Locale.ROOT) + "@example.org";
        String id = body(browser.register(email), 201).get("id").asString();
        String url = ISSUER + "/userinfo";
        var api = new OAuthTestClient();
        assertThat(api.json(method, url, null, null).statusCode()).isEqualTo(401);

        var oauth = body(browser.signIn(email, USER_CLIENT, "users.self"), 200);
        assertThat(api.json(method, url, null, oauth.get("access_token").asString()).statusCode()).isEqualTo(403);
        var oidc = body(browser.signIn(email, USER_CLIENT, "openid users.self"), 200);
        var info = body(api.json(method, url, null, oidc.get("access_token").asString()), 200);
        assertThat(info.path("sub").asString()).isEqualTo(id);
        assertThat(info.propertyNames()).doesNotContain("password", "passwordHash");
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "POST"})
    void relyingPartyLogoutEndsTheSessionUsingAnIdTokenHint(String method) throws Exception {
        String email = "end-session-" + method.toLowerCase(java.util.Locale.ROOT) + "@example.org";
        body(browser.register(email), 201);
        var tokens = body(browser.signIn(email, USER_CLIENT, "openid"), 200);
        var fields = Map.of("id_token_hint", tokens.get("id_token").asString());
        var response = method.equals("GET") ? browser.getHtml(ISSUER + "/connect/logout?" + form(fields))
                : browser.postForm("/connect/logout", fields, null);
        assertThat(browser.location(response).toString()).isEqualTo(ISSUER + "/");
        assertLoginRequired();
    }

    @Test
    void relyingPartyLogoutRequiresAnIdTokenHint() throws Exception {
        var response = browser.getHtml(ISSUER + "/connect/logout");
        assertThat(response.statusCode()).isEqualTo(400);
    }

    private JsonNode getJson(String path) throws Exception {
        return body(browser.json("GET", ISSUER + path, null, null), 200);
    }

    private void assertLoginRequired() throws Exception {
        var request = Map.of("client_id", USER_CLIENT, "response_type", "code", "redirect_uri", CALLBACK,
                "scope", "users.self", "code_challenge_method", "S256", "code_challenge", "c".repeat(43));
        var next = browser.getHtml(ISSUER + "/oauth2/authorize?" + form(request));
        assertThat(browser.location(next).getPath()).isEqualTo("/login");
    }
}
