package com.commercehub.order.client;

import java.math.BigDecimal;
import java.util.List;

import com.commercehub.order.exception.DependencyException;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class CartClient {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Snapshot(List<Line> items, String currency) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Line(long productId, String sku, int quantity, BigDecimal unitPrice) {}

    private final RestClient http;
    private final ServiceCredentials credentials;

    public CartClient(@Qualifier("cartHttp") RestClient http, ServiceCredentials credentials) {
        this.http = http;
        this.credentials = credentials;
    }

    public Snapshot snapshot(String subject) {
        try {
            var snapshot = http.get().uri("/internal/v1/checkout-carts/{subject}", subject)
                    .headers(headers -> headers.setBearerAuth(credentials.token("cart-reader")))
                    .retrieve().body(Snapshot.class);
            if (snapshot == null || snapshot.items() == null || snapshot.items().stream().anyMatch(line ->
                    line == null || line.productId() <= 0 || line.quantity() <= 0 || line.sku() == null || line.unitPrice() == null)) {
                throw new DependencyException("Cart Service");
            }
            return snapshot;
        } catch (RestClientException | IllegalStateException error) {
            throw new DependencyException("Cart Service", error);
        }
    }
}
