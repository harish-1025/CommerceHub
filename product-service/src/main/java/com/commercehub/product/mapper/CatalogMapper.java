package com.commercehub.product.mapper;

import com.commercehub.product.dto.response.CategoryView;
import com.commercehub.product.dto.response.ProductView;
import com.commercehub.product.entity.Category;
import com.commercehub.product.entity.Product;
import org.springframework.stereotype.Component;

@Component
public class CatalogMapper {
    public CategoryView toResponse(Category category) {
        return new CategoryView(category.getSlug(), category.getName());
    }

    public ProductView toResponse(Product product) {
        Category category = product.getCategory();
        return new ProductView(product.getId(), product.getSku(), product.getName(), product.getDescription(),
                product.getPrice(), product.getCurrency(), product.getStatus(),
                category == null ? null : toResponse(category));
    }
}
