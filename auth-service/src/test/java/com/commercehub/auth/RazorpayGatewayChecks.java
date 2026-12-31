package com.commercehub.auth;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import tools.jackson.databind.JsonNode;
import static com.commercehub.auth.OAuthTestClient.*;
import static org.assertj.core.api.Assertions.assertThat;

final class RazorpayGatewayChecks implements AutoCloseable {
    static final String WEBHOOK_SECRET = "test-webhook-secret";
    private final String edge;
    private final RazorpayTestProvider provider;

    RazorpayGatewayChecks(String edge) throws IOException {
        this.edge = edge;
        this.provider = new RazorpayTestProvider();
    }

    String url() { return provider.url(); }

    void pay(OAuthTestClient shopper, String email, String orderToken, String orderId) throws Exception {
        String token = start(shopper, email, orderToken, orderId);
        var link = provider.forOrder(orderId);
        notifyTwice(shopper, link, "paid");
        awaitOutcome(shopper, orderId, token, orderToken, "CONFIRMED", "CONFIRMED");
        assertThat(link.refundAttempts.get()).isZero();
    }

    void cancelThenReportLateCapture(OAuthTestClient shopper, String email, String orderToken, String orderId) throws Exception {
        String token = start(shopper, email, orderToken, orderId);
        var link = provider.forOrder(orderId);
        notifyTwice(shopper, link, "cancelled");
        awaitOutcome(shopper, orderId, token, orderToken, "CLOSED", "PAYMENT_CANCELLED");
        // Simulate a late authoritative capture after the unpaid settlement released inventory.
        notifyTwice(shopper, link, "paid");
        awaitOutcome(shopper, orderId, token, orderToken, "REFUNDED", "REFUNDED");
        assertThat(link.refundAttempts.get()).isEqualTo(2);
    }

    void verifyOtherBuyerCannotAccess(OAuthTestClient buyer, String email, String orderId) throws Exception {
        String token = body(buyer.signIn(email, "commercehub-web-payment-service",
                AuthServerFixture.PAYMENT_WEB_SECRET, "payments.self"), 200).required("access_token").asString();
        String path = edge + "/api/v1/payments/orders/" + orderId;
        assertThat(buyer.json("GET", path, null, token).statusCode()).isEqualTo(404);
        assertThat(buyer.json("POST", path, null, token).statusCode()).isEqualTo(404);
        assertThat(provider.forOrder(orderId).creationAttempts.get()).isOne();
    }

    private String start(OAuthTestClient shopper, String email, String orderToken, String orderId) throws Exception {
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
        assertThat(provider.forOrder(orderId).creationAttempts.get()).isOne();
        return token;
    }

    private void notifyTwice(OAuthTestClient shopper, RazorpayTestProvider.Link link, String state) throws Exception {
        link.status = state;
        String notice = JSON.writeValueAsString(Map.of("event", "payment_link." + state,
                "payload", Map.of("payment_link", Map.of("entity", link.snapshot()))));
        var mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(WEBHOOK_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        var headers = Map.of("X-Razorpay-Event-Id", link.orderId + "-" + state, "X-Razorpay-Signature",
                HexFormat.of().formatHex(mac.doFinal(notice.getBytes(StandardCharsets.UTF_8))));
        for (int i = 0; i < 2; i++) {
            assertThat(shopper.json("POST", edge + "/webhooks/v1/razorpay", notice, null, headers).statusCode()).isEqualTo(204);
        }
    }

    private void awaitOutcome(OAuthTestClient shopper, String orderId, String token, String orderToken,
                              String paymentState, String orderState) throws Exception {
        String path = edge + "/api/v1/payments/orders/" + orderId;
        var limit = Instant.now().plusSeconds(65);
        while (true) {
            var payment = body(shopper.json("GET", path, null, token), 200);
            if (payment.required("state").asString().equals(paymentState)) break;
            assertThat(Instant.now()).as("waiting for %s, last payment %s", paymentState, payment).isBefore(limit);
            Thread.sleep(1100);
        }
        assertThat(body(shopper.json("GET", edge + "/api/v1/orders/" + orderId, null, orderToken), 200)
                .required("status").asString()).isEqualTo(orderState);
    }

    @Override
    public void close() { provider.close(); }
}
