package com.commercehub.order.client;

import java.math.BigDecimal;

import com.commercehub.order.exception.DependencyException;
import com.commercehub.order.exception.CheckoutConflict;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class CatalogClient {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Product(Long id, String sku, String name, BigDecimal price, String currency, String status) {}

    private final RestClient http;

    public CatalogClient(@Qualifier("catalogHttp") RestClient http) {
        this.http = http;
    }

    public Product publishedProduct(long id) {
        Product product;
        try {
            product = http.get().uri("/api/v1/products/{id}", id).retrieve().body(Product.class);
        } catch (HttpClientErrorException.NotFound missing) {
            throw new CheckoutConflict("A product is no longer published. Review your cart before checking out.");
        } catch (RestClientException | IllegalStateException error) {
            throw new DependencyException("Product Service", error);
        }
        if (product == null || product.id() == null || product.id() != id
                || product.sku() == null || product.sku().isBlank() || product.name() == null || product.name().isBlank()
                || product.price() == null || product.price().signum() <= 0 || product.price().stripTrailingZeros().scale() > 4
                || product.price().compareTo(new BigDecimal("1000000000000")) >= 0
                || product.currency() == null || !product.currency().matches("[A-Z]{3}")
                || !"PUBLISHED".equals(product.status())) {
            throw new DependencyException("Product Service");
        }
        return product;
    }
}
