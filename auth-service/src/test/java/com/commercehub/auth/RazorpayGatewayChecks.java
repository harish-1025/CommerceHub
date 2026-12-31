package com.commercehub.auth;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import tools.jackson.databind.JsonNode;
import static com.commercehub.auth.OAuthTestClient.*;
import static org.assertj.core.api.Assertions.assertThat;

final class RazorpayGatewayChecks implements AutoCloseable {
    static final String WEBHOOK_SECRET = "test-webhook-secret";
    private final String edge;
    private final HttpServer server;
    private final AtomicInteger creations = new AtomicInteger();
    private volatile String reference;
    private volatile boolean captured;

    RazorpayGatewayChecks(String edge) throws IOException {
        this.edge = edge;
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/payment_links", this::respond);
        server.start();
    }

    String url() { return "http://127.0.0.1:" + server.getAddress().getPort() + "/v1"; }

    private void respond(HttpExchange exchange) throws IOException {
        try (exchange) {
            boolean authorized = basic("rzp_test_fixture", "test-provider-secret").equals(exchange.getRequestHeaders().getFirst("Authorization"));
            if (!authorized) {
                exchange.sendResponseHeaders(401, -1);
                return;
            }
            Object response;
            if ("POST".equals(exchange.getRequestMethod())) {
                var request = JSON.readTree(exchange.getRequestBody());
                reference = request.required("reference_id").asString();
                if (request.required("amount").asLong() != 8400 || !request.required("currency").asString().equals("USD")
                        || request.required("accept_partial").asBoolean() || creations.incrementAndGet() != 1) {
                    exchange.sendResponseHeaders(400, -1);
                    return;
                }
                response = link();
            } else if (exchange.getRequestURI().getQuery() != null) {
                response = Map.of("payment_links", reference == null ? List.of() : List.of(link()));
            } else {
                response = link();
            }
            byte[] bytes = JSON.writeValueAsBytes(response);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }

    private Map<String, Object> link() {
        return Map.of("id", "plink_fixture", "reference_id", reference, "amount", 8400, "currency", "USD",
                "amount_paid", captured ? 8400 : 0, "status", captured ? "paid" : "created",
                "short_url", "https://example.test/checkout", "payments", captured
                        ? List.of(Map.of("status", "captured", "payment_id", "pay_fixture", "amount", 8400)) : List.of());
    }

    void pay(OAuthTestClient shopper, String email, String orderToken, String orderId) throws Exception {
        String token = body(shopper.signIn(email, "commercehub-web-payment-service",
                AuthServerFixture.PAYMENT_WEB_SECRET, "payments.self"), 200).required("access_token").asString();
        String path = edge + "/api/v1/payments/orders/" + orderId;
        assertThat(shopper.json("POST", path, null, orderToken).statusCode()).isEqualTo(401);
        var deadline = Instant.now().plusSeconds(70);
        JsonNode payment;
        do {
            var response = shopper.json("POST", path, null, token);
            if (response.statusCode() == 200) {
                payment = body(response, 200);
                break;
            }
            assertThat(response.statusCode()).as(response.body()).isIn(202, 503);
            assertThat(Instant.now()).isBefore(deadline);
            Thread.sleep(1100);
        } while (true);
        assertThat(payment.required("checkoutUrl").asString()).isEqualTo("https://example.test/checkout");
        assertThat(body(shopper.json("POST", path, null, token), 200).required("amountMinor").asLong()).isEqualTo(8400);
        assertThat(reference).isEqualTo(orderId);
        captured = true;
        String notice = JSON.writeValueAsString(Map.of("event", "payment_link.paid",
                "payload", Map.of("payment_link", Map.of("entity", link()))));
        var mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(WEBHOOK_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        var headers = Map.of("X-Razorpay-Event-Id", "fixture-event", "X-Razorpay-Signature",
                HexFormat.of().formatHex(mac.doFinal(notice.getBytes(StandardCharsets.UTF_8))));
        for (int i = 0; i < 2; i++) {
            assertThat(shopper.json("POST", edge + "/webhooks/v1/razorpay", notice, null, headers).statusCode()).isEqualTo(204);
        }
        var limit = Instant.now().plusSeconds(45);
        do {
            payment = body(shopper.json("GET", path, null, token), 200);
            if (payment.required("state").asString().equals("CONFIRMED")) break;
            assertThat(Instant.now()).as(payment.toString()).isBefore(limit);
            Thread.sleep(1100);
        } while (true);
        assertThat(body(shopper.json("GET", edge + "/api/v1/orders/" + orderId, null, orderToken), 200)
                .required("status").asString()).isEqualTo("CONFIRMED");
        assertThat(creations.get()).isEqualTo(1);
    }

    public void close() { server.stop(0); }
}
