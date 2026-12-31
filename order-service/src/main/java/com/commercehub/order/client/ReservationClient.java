package com.commercehub.order.client;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import com.commercehub.order.entity.Order;
import com.commercehub.order.entity.OrderItem;
import com.commercehub.order.exception.DependencyException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class ReservationClient {
    record Line(String sku, int quantity) {}
    record Request(String orderReference, List<Line> items) {}
    public record Receipt(UUID id, String orderReference, String status, Instant expiresAt, Map<String, Integer> items) {}
    public static class StockUnavailable extends RuntimeException {}

    private final RestClient http;
    private final ServiceCredentials credentials;

    public ReservationClient(@Qualifier("inventoryHttp") RestClient http, ServiceCredentials credentials) {
        this.http = http;
        this.credentials = credentials;
    }

    public Optional<Receipt> lookup(Order order) {
        try {
            var receipt = http.get().uri("/internal/v1/reservations/{id}", order.id())
                    .headers(h -> h.setBearerAuth(credentials.token("inventory-writer"))).retrieve().body(Receipt.class);
            return Optional.of(checked(order, receipt));
        } catch (HttpClientErrorException.NotFound absent) {
            return Optional.empty();
        } catch (RestClientException | IllegalStateException error) {
            throw new DependencyException("Inventory Service", error);
        }
    }

    public Receipt reserve(Order order) {
        var lines = order.items().stream().map(item -> new Line(item.sku(), item.quantity())).toList();
        try {
            var receipt = http.post().uri("/internal/v1/reservations")
                    .headers(h -> h.setBearerAuth(credentials.token("inventory-writer")))
                    .header("Idempotency-Key", order.id().toString()).body(new Request(order.id().toString(), lines))
                    .retrieve().body(Receipt.class);
            return checked(order, receipt);
        } catch (HttpClientErrorException.Conflict | HttpClientErrorException.NotFound rejected) {
            throw new StockUnavailable();
        } catch (RestClientException | IllegalStateException error) {
            throw new DependencyException("Inventory Service", error);
        }
    }

    public Receipt settle(Order order, boolean captured) {
        String command = captured ? "commit" : "release";
        try {
            var receipt = http.put().uri("/internal/v1/reservations/{id}/{command}", order.id(), command)
                    .headers(h -> h.setBearerAuth(credentials.token("inventory-writer"))).retrieve().body(Receipt.class);
            return checked(order, receipt);
        } catch (HttpClientErrorException.Conflict conflict) {
            return lookup(order).orElseThrow(() -> new DependencyException("Inventory Service"));
        } catch (RestClientException | IllegalStateException error) {
            throw new DependencyException("Inventory Service", error);
        }
    }

    private Receipt checked(Order order, Receipt receipt) {
        var expected = order.items().stream().collect(Collectors.toMap(OrderItem::sku, OrderItem::quantity));
        if (receipt == null || !order.id().equals(receipt.id()) || !order.id().toString().equals(receipt.orderReference())
                || !expected.equals(receipt.items()) || receipt.status() == null || receipt.expiresAt() == null) {
            throw new DependencyException("Inventory Service");
        }
        return receipt;
    }
}
