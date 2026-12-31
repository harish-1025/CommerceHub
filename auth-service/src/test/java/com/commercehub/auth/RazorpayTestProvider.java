package com.commercehub.auth;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import static com.commercehub.auth.OAuthTestClient.JSON;
import static com.commercehub.auth.OAuthTestClient.basic;

final class RazorpayTestProvider implements AutoCloseable {
    private final HttpServer server;
    private final Map<String, Link> links = new ConcurrentHashMap<>();

    RazorpayTestProvider() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/", this::handle);
        server.start();
    }

    String url() { return "http://127.0.0.1:" + server.getAddress().getPort() + "/v1"; }

    Link forOrder(String orderId) { return links.get(orderId); }

    static final class Link {
        final String orderId;
        final AtomicInteger creationAttempts = new AtomicInteger(1);
        final AtomicInteger refundAttempts = new AtomicInteger();
        volatile String status = "created";

        Link(String orderId) { this.orderId = orderId; }

        Map<String, Object> snapshot() {
            String current = status;
            boolean paid = current.equals("paid");
            return Map.of("id", "plink_" + orderId, "reference_id", orderId, "amount", 8400, "currency", "USD",
                    "amount_paid", paid ? 8400 : 0, "status", current, "short_url", "https://example.test/checkout",
                    "payments", paid ? List.of(Map.of("status", "captured", "amount", 8400, "payment_id", "pay_" + orderId)) : List.of());
        }

        Map<String, Object> refund(String state) {
            return Map.of("id", "rfnd_" + orderId, "payment_id", "pay_" + orderId, "amount", 8400,
                    "currency", "USD", "status", state);
        }
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (!basic("rzp_test_fixture", "test-provider-secret").equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                exchange.sendResponseHeaders(401, -1);
                return;
            }
            String path = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();
            if (path.equals("/v1/payment_links") && method.equals("POST")) {
                createLink(exchange);
            } else if (path.equals("/v1/payment_links") && method.equals("GET")) {
                String query = exchange.getRequestURI().getQuery();
                Link link = query != null && query.startsWith("reference_id=") ? links.get(query.substring("reference_id=".length())) : null;
                json(exchange, Map.of("payment_links", link == null ? List.of() : List.of(link.snapshot())));
            } else if (path.startsWith("/v1/payment_links/plink_") && method.equals("GET")) {
                Link link = links.get(path.substring("/v1/payment_links/plink_".length()));
                if (link == null) exchange.sendResponseHeaders(404, -1);
                else json(exchange, link.snapshot());
            } else if (path.startsWith("/v1/payments/pay_")) {
                refund(exchange, path.substring("/v1/payments/pay_".length()).split("/"));
            } else {
                exchange.sendResponseHeaders(404, -1);
            }
        }
    }

    private void createLink(HttpExchange exchange) throws IOException {
        var request = JSON.readTree(exchange.getRequestBody());
        String order = request.required("reference_id").asString();
        if (request.required("amount").asLong() != 8400 || !request.required("currency").asString().equals("USD")
                || request.required("accept_partial").asBoolean()) {
            exchange.sendResponseHeaders(400, -1);
            return;
        }
        Link existing = links.putIfAbsent(order, new Link(order));
        if (existing != null) {
            existing.creationAttempts.incrementAndGet();
            exchange.sendResponseHeaders(409, -1);
            return;
        }
        // Creation succeeded remotely. Recovery must find the link by its reference.
        exchange.sendResponseHeaders(503, -1);
    }

    private void refund(HttpExchange exchange, String[] parts) throws IOException {
        Link link = links.get(parts[0]);
        if (link != null && parts.length == 2 && parts[1].equals("refund") && exchange.getRequestMethod().equals("POST")) {
            var request = JSON.readTree(exchange.getRequestBody());
            if (!link.status.equals("paid") || !link.orderId.equals(exchange.getRequestHeaders().getFirst("X-Refund-Idempotency"))
                    || request.required("amount").asLong() != 8400 || !link.orderId.equals(request.required("receipt").asString())
                    || !"normal".equals(request.required("speed").asString())) {
                exchange.sendResponseHeaders(400, -1);
                return;
            }
            // The first response is lost after accepting the refund. A retry retrieves the same refund.
            if (link.refundAttempts.incrementAndGet() == 1) exchange.sendResponseHeaders(503, -1);
            else json(exchange, link.refund("pending"));
        } else if (link != null && parts.length == 3 && parts[1].equals("refunds") && parts[2].equals("rfnd_" + link.orderId)
                && exchange.getRequestMethod().equals("GET") && link.refundAttempts.get() > 0) {
            json(exchange, link.refund("processed"));
        } else {
            exchange.sendResponseHeaders(404, -1);
        }
    }

    private void json(HttpExchange exchange, Object payload) throws IOException {
        byte[] bytes = JSON.writeValueAsBytes(payload);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    @Override
    public void close() { server.stop(0); }
}
