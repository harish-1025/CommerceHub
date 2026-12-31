package com.commercehub.auth;

import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import tools.jackson.databind.JsonNode;
import static com.commercehub.auth.AuthServerFixture.*;
import static com.commercehub.auth.OAuthTestClient.*;
import static org.assertj.core.api.Assertions.assertThat;

final class CheckoutGatewayChecks {
    private final String edge;
    private final String orders;
    private final long productId;

    CheckoutGatewayChecks(String edge, long productId) {
        this.edge = edge;
        this.orders = edge + "/api/v1/orders";
        this.productId = productId;
    }

    String token(OAuthTestClient browser, String email, String scope) throws Exception {
        return body(browser.signIn(email, "commercehub-web-order-service", ORDER_WEB_SECRET, scope), 200)
                .required("access_token").asString();
    }

    SavedOrder exercise(OAuthTestClient shopper, String orderToken, String cartToken, RazorpayGatewayChecks payments) throws Exception {
        assertThat(shopper.json("GET", orders, null, cartToken).statusCode()).isEqualTo(401);
        assertThat(shopper.json("GET", orders, null, null).statusCode()).isEqualTo(401);
        String identityOnly = token(shopper, "gateway-shopper@example.org", "openid");
        assertThat(shopper.json("GET", orders, null, identityOnly).statusCode()).isEqualTo(403);
        assertThat(shopper.json("GET", edge + "/internal/v1/checkout-carts/" + UUID.randomUUID(), null, orderToken)
                .statusCode()).isEqualTo(404);
        var buyer = new Buyer(shopper, orderToken);
        String key = UUID.randomUUID().toString();
        assertThat(shopper.json("POST", orders + "/checkout", confirmation(3, 21), orderToken).statusCode()).isEqualTo(400);
        assertThat(submit(buyer, key, 3, 20).statusCode()).isEqualTo(409);
        var placed = terminal(buyer, submit(buyer, key, 3, 21));
        assertThat(placed.required("status").asString()).isEqualTo("AWAITING_PAYMENT");
        assertThat(placed.required("subtotal").decimalValue()).isEqualByComparingTo("63");
        String id = placed.required("id").asString();
        assertThat(body(submit(buyer, key, 3, 21), 200).required("id").asString()).isEqualTo(id);
        assertThat(submit(buyer, key, 2, 21).statusCode()).isEqualTo(409);
        var history = body(shopper.json("GET", orders + "?page=0&size=1", null, orderToken), 200);
        assertThat(history.size()).isEqualTo(1);
        assertThat(history.at("/0/id").asString()).isEqualTo(id);
        assertThat(history.at("/0/subtotal").decimalValue()).isEqualByComparingTo("63");
        assertThat(body(shopper.json("GET", orders + "?page=1&size=1", null, orderToken), 200).size()).isZero();
        assertThat(shopper.json("GET", orders + "?size=101", null, orderToken).statusCode()).isEqualTo(400);
        assertThat(shopper.json("GET", orders + "?page=-1", null, orderToken).statusCode()).isEqualTo(400);
        assertThat(body(shopper.json("GET", orders + "/" + id, null, orderToken), 200)).isEqualTo(placed);
        assertThat(available(shopper)).isEqualTo(4);

        var first = newBuyer("last-stock-a");
        var second = newBuyer("last-stock-b");
        assertThat(first.http().json("GET", orders + "/" + id, null, first.token()).statusCode()).isEqualTo(404);
        NotificationGatewayChecks.Expected expected;
        try (var workers = Executors.newFixedThreadPool(2)) {
            // Each shopper is entitled to an independent checkout even when the same key is supplied.
            var a = workers.submit(() -> terminal(first, submit(first, key, 4, 21)));
            var b = workers.submit(() -> terminal(second, submit(second, key, 4, 21)));
            var firstOrder = a.get(40, TimeUnit.SECONDS);
            var secondOrder = b.get(40, TimeUnit.SECONDS);
            assertThat(List.of(id, firstOrder.required("id").asString(), secondOrder.required("id").asString()))
                    .doesNotHaveDuplicates();
            assertThat(List.of(firstOrder.required("status").asString(), secondOrder.required("status").asString()))
                    .containsExactlyInAnyOrder("AWAITING_PAYMENT", "STOCK_REJECTED");
            boolean firstWon = firstOrder.required("status").asString().equals("AWAITING_PAYMENT");
            var winner = firstWon ? first : second;
            var won = firstWon ? firstOrder : secondOrder;
            String email = firstWon ? "last-stock-a@example.org" : "last-stock-b@example.org";
            payments.cancelThenReportLateCapture(winner.http(), email, winner.token(), won.required("id").asString());
            assertThat(available(shopper)).as("refunded stock can be sold again").isEqualTo(4);

            String purchaseKey = UUID.randomUUID().toString();
            var replacement = terminal(winner, submit(winner, purchaseKey, 4, 21));
            assertThat(replacement.required("status").asString()).isEqualTo("AWAITING_PAYMENT");
            String confirmed = replacement.required("id").asString();
            payments.pay(winner.http(), email, winner.token(), confirmed);
            var replay = body(submit(winner, purchaseKey, 4, 21), 200);
            assertThat(replay.required("id").asString()).isEqualTo(confirmed);
            assertThat(replay.required("status").asString()).isEqualTo("CONFIRMED");
            var loser = firstWon ? second : first;
            payments.verifyOtherBuyerCannotAccess(loser.http(), firstWon ? "last-stock-b@example.org" : "last-stock-a@example.org", confirmed);
            expected = new NotificationGatewayChecks.Expected(email, confirmed, won.required("id").asString());
        }
        assertThat(available(shopper)).isZero();
        return new SavedOrder(orders, key, confirmation(3, 21), placed, expected);
    }

    record SavedOrder(String ordersUrl, String key, String confirmation, JsonNode snapshot,
                      NotificationGatewayChecks.Expected notifications) {
        void verifyAfterOutage(OAuthTestClient shopper, String token) throws Exception {
            var id = snapshot.required("id").asString();
            assertThat(body(shopper.json("GET", ordersUrl + "/" + id, null, token), 200)).isEqualTo(snapshot);
            var history = body(shopper.json("GET", ordersUrl, null, token), 200);
            assertThat(history.size()).isEqualTo(1);
            assertThat(history.at("/0/id").asString()).isEqualTo(id);
            var replay = shopper.json("POST", ordersUrl + "/checkout", confirmation, token, Map.of("Idempotency-Key", key));
            assertThat(body(replay, 200)).isEqualTo(snapshot);
            assertThat(replay.headers().firstValue("Location").map(java.net.URI::create)
                    .map(java.net.URI::getPath)).contains("/api/v1/orders/" + id);
        }
    }

    private record Buyer(OAuthTestClient http, String token) {}

    private Buyer newBuyer(String label) throws Exception {
        var browser = new OAuthTestClient();
        String email = label + "@example.org";
        body(browser.register(email), 201);
        String cart = body(browser.signIn(email, "commercehub-web-cart-service", CART_SECRET, "cart.self"), 200)
                .required("access_token").asString();
        body(browser.json("PUT", edge + "/api/v1/cart/items/" + productId, "{\"quantity\":4}", cart), 200);
        return new Buyer(browser, token(browser, email, "orders.self"));
    }

    private int available(OAuthTestClient browser) throws Exception {
        return body(browser.json("GET", edge + "/api/v1/inventory/availability/EDGE-GUIDE", null, null), 200)
                .required("available").asInt();
    }

    private String confirmation(int quantity, int price) {
        return JSON.writeValueAsString(Map.of("currency", "USD", "items",
                List.of(Map.of("productId", productId, "quantity", quantity, "unitPrice", price))));
    }

    private HttpResponse<String> submit(Buyer buyer, String key, int quantity, int price) throws Exception {
        return buyer.http().json("POST", orders + "/checkout", confirmation(quantity, price), buyer.token(),
                Map.of("Idempotency-Key", key));
    }

    private JsonNode terminal(Buyer buyer, HttpResponse<String> response) throws Exception {
        assertThat(response.statusCode()).as(response.body()).isIn(200, 201, 202, 409);
        var order = JSON.readTree(response.body());
        var deadline = Instant.now().plusSeconds(30);
        while ("PENDING_RESERVATION".equals(order.required("status").asString()) && Instant.now().isBefore(deadline)) {
            Thread.sleep(1000);
            order = body(buyer.http().json("GET", orders + "/" + order.required("id").asString(), null, buyer.token()), 200);
        }
        return order;
    }
}
