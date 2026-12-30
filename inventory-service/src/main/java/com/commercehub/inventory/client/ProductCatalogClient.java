package com.commercehub.inventory.client;

import com.commercehub.inventory.exception.CatalogUnavailable;
import com.commercehub.inventory.exception.InventoryConflict;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.util.NoSuchElementException;

@Component
public class ProductCatalogClient {
    private final RestClient catalog;

    public ProductCatalogClient(@Value("${inventory.catalog-url}") String baseUrl,
                                @Value("${inventory.catalog-connect-timeout:2s}") Duration connectTimeout,
                                @Value("${inventory.catalog-read-timeout:3s}") Duration readTimeout) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeout);
        factory.setReadTimeout(readTimeout);
        this.catalog = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }

    private record PublishedProduct(Long id, String sku) {
    }

    public void verify(long productId, String sku) {
        PublishedProduct product;
        try {
            product = catalog.get().uri("/api/v1/products/{id}", productId)
                    .retrieve().body(PublishedProduct.class);
        } catch (HttpClientErrorException.NotFound missing) {
            throw new NoSuchElementException("Published product not found");
        } catch (RestClientException failure) {
            throw new CatalogUnavailable(failure);
        }
        if (product == null || product.id() == null || product.sku() == null) {
            throw new CatalogUnavailable(null);
        }
        if (product.id() != productId || !sku.equals(product.sku())) {
            throw new InventoryConflict("Product ID and SKU do not match");
        }
    }
}
