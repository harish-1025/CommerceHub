package com.commercehub.cart.client;

import com.commercehub.cart.exception.CartConflictException;
import com.commercehub.cart.exception.DependencyException;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class InventoryClient {
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Availability(String sku, Long available) {}

    private final RestClient http;

    public InventoryClient(@Qualifier("inventoryHttp") RestClient http) {
        this.http = http;
    }

    public void requireAvailable(String sku, int quantity) {
        Availability stock;
        try {
            stock = http.get().uri("/api/v1/inventory/availability/{sku}", sku).retrieve().body(Availability.class);
        } catch (HttpClientErrorException.NotFound missing) {
            throw new CartConflictException("Stock has not been initialized for this product");
        } catch (RestClientException | IllegalStateException error) {
            throw new DependencyException("Inventory Service", error);
        }
        if (stock == null || !sku.equals(stock.sku()) || stock.available() == null || stock.available() < 0) {
            throw new DependencyException("Inventory Service");
        }
        if (stock.available() < quantity) {
            throw new CartConflictException("Requested quantity exceeds available stock");
        }
    }
}
