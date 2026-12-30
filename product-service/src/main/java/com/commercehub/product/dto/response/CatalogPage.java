package com.commercehub.product.dto.response;

import org.springframework.data.domain.Page;

import java.util.List;

public record CatalogPage<T>(List<T> items, int page, int size, long totalItems, int totalPages) {
    public static <T> CatalogPage<T> from(Page<T> result) {
        return new CatalogPage<>(result.getContent(), result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages());
    }
}
