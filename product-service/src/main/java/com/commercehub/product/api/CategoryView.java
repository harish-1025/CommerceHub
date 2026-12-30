package com.commercehub.product.api;

import com.commercehub.product.catalog.Category;

public record CategoryView(String slug, String name) {
    public static CategoryView from(Category category) {
        return new CategoryView(category.getSlug(), category.getName());
    }
}
