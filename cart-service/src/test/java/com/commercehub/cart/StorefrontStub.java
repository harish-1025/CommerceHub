package com.commercehub.cart;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpServer;

final class StorefrontStub implements AutoCloseable {
    private record Reply(int status, String json) {}

    private final Map<String, Reply> replies = new ConcurrentHashMap<>();
    private final AtomicInteger calls = new AtomicInteger();
    private final HttpServer server;

    StorefrontStub() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException("Could not start storefront fixture", e);
        }
        server.createContext("/", exchange -> {
            try (exchange) {
                calls.incrementAndGet();
                var reply = replies.getOrDefault(exchange.getRequestURI().getPath(), new Reply(404, "{}"));
                byte[] bytes = reply.json().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(reply.status(), bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    int calls() {
        return calls.get();
    }

    void reply(String path, int status, String body) {
        replies.put(path, new Reply(status, body));
    }

    void product(long id, String currency, String price) {
        reply("/api/v1/products/" + id, 200, """
                {"id":%d,"sku":"SKU-%d","name":"Book","price":%s,"currency":"%s","status":"PUBLISHED","category":{}}
                """.formatted(id, id, price, currency));
        reply("/api/v1/inventory/availability/SKU-" + id, 200, """
                {"sku":"SKU-%d","available":12}
                """.formatted(id));
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
