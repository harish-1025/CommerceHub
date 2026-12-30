package com.commercehub.product.dto.response;

import com.commercehub.product.enums.PublicationStatus;

import java.math.BigDecimal;

public record ProductView(Long id, String sku, String name, String description, BigDecimal price,
                          String currency, PublicationStatus status, CategoryView category) {
}
