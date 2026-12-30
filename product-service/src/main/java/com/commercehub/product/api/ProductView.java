package com.commercehub.product.api;

import com.commercehub.product.catalog.Product;
import com.commercehub.product.catalog.PublicationStatus;

import java.math.BigDecimal;

public record ProductView(Long id, String sku, String name, String description, BigDecimal price,
                          String currency, PublicationStatus status, CategoryView category) {
    public static ProductView from(Product product) {
        return new ProductView(product.getId(), product.getSku(), product.getName(), product.getDescription(),
                product.getPrice(), product.getCurrency(), product.getStatus(),
                product.getCategory() == null ? null : CategoryView.from(product.getCategory()));
    }
}
