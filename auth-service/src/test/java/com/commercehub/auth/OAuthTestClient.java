package com.commercehub.auth;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class OAuthTestClient {

    static final String USER_CLIENT = "commercehub-web-user-service";
    static final String PASSWORD = "unique-test-password";
    static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpClient http = HttpClient.newBuilder()
            .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    HttpResponse<String> register(String email) throws Exception {
        return json("POST", AuthServerFixture.ISSUER + "/api/v1/auth/accounts",
                JSON.writeValueAsString(Map.of("email", email, "password", PASSWORD)), null);
    }

    HttpResponse<String> json(String method, String url, String body, String token) throws Exception {
        return json(method, url, body, token, Map.of());
    }

    HttpResponse<String> json(String method, String url, String body, String token, Map<String, String> headers)
            throws Exception {
        var request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json");
        headers.forEach(request::header);
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return send(request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body)).build());
    }

    HttpResponse<String> signIn(String email, String clientId, String scope) throws Exception {
        return signIn(email, clientId, AuthServerFixture.USER_SECRET, scope);
    }

    HttpResponse<String> signIn(String email, String clientId, String clientSecret, String scope) throws Exception {
        return exchange(authorize(email, clientId, scope, false), clientId, clientSecret);
    }

    record AuthorizationCode(String value, String verifier) {}

    AuthorizationCode authorize(String email, String clientId, String scope, boolean formPost) throws Exception {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        String verifier = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        var parameters = Map.of(
                "response_type", "code", "client_id", clientId, "redirect_uri", AuthServerFixture.CALLBACK,
                "scope", scope, "code_challenge_method", "S256", "code_challenge", challenge, "state", "test-state");

        HttpResponse<String> response = formPost ? postForm("/oauth2/authorize", parameters, null)
                : getHtml(AuthServerFixture.ISSUER + "/oauth2/authorize?" + form(parameters));
        if (location(response).getPath().equals("/login")) {
            String loginForm = getHtml(location(response).toString()).body();
            response = postForm("/login", Map.of("username", email, "password", PASSWORD, "_csrf", csrf(loginForm)), null);
            response = getHtml(location(response).toString());
        }

        URI redirect = location(response);
        assertThat(redirect.toString()).startsWith(AuthServerFixture.CALLBACK + "?");
        var params = java.util.Arrays.stream(redirect.getRawQuery().split("&"))
                .map(part -> part.split("=", 2))
                .collect(Collectors.toMap(pair -> pair[0], pair -> URLDecoder.decode(pair[1], StandardCharsets.UTF_8)));
        assertThat(params).containsEntry("state", "test-state").containsKey("code");
        return new AuthorizationCode(params.get("code"), verifier);
    }

    HttpResponse<String> exchange(AuthorizationCode code, String clientId, String clientSecret) throws Exception {
        return postForm("/oauth2/token", Map.of("grant_type", "authorization_code", "code", code.value(),
                "redirect_uri", AuthServerFixture.CALLBACK, "code_verifier", code.verifier()), basic(clientId, clientSecret));
    }

    static String csrf(String form) {
        var field = Pattern.compile("name=\"_csrf\"[^>]*value=\"([^\"]+)\"").matcher(form);
        assertThat(field.find()).as("form has a CSRF token").isTrue();
        return field.group(1);
    }

    HttpResponse<String> postForm(String path, Map<String, String> fields, String basicAuth) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(AuthServerFixture.ISSUER + path))
                .header("Content-Type", "application/x-www-form-urlencoded");
        if (basicAuth != null) {
            request.header("Authorization", basicAuth);
        }
        return send(request.POST(HttpRequest.BodyPublishers.ofString(form(fields))).build());
    }

    static JsonNode body(HttpResponse<String> response, int expectedStatus) {
        assertThat(response.statusCode()).as("HTTP response: %s", response.statusCode()).isEqualTo(expectedStatus);
        return JSON.readTree(response.body());
    }

    static String basic(String client, String secret) {
        return "Basic " + Base64.getEncoder().encodeToString((client + ":" + secret).getBytes(StandardCharsets.UTF_8));
    }

    HttpResponse<String> getHtml(String url) throws Exception {
        return send(HttpRequest.newBuilder(URI.create(url)).header("Accept", "text/html").GET().build());
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    URI location(HttpResponse<String> response) {
        assertThat(response.statusCode()).as("redirect from %s", response.uri().getPath()).isIn(302, 303);
        return response.uri().resolve(response.headers().firstValue("Location").orElseThrow());
    }

    static String form(Map<String, String> fields) {
        return fields.entrySet().stream().map(entry -> URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8)
                + "=" + URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8)).collect(Collectors.joining("&"));
    }
}
