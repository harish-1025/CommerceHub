package com.commercehub.product.api;

import com.commercehub.product.catalog.ProductService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/products")
public class CatalogController {
    private final ProductService products;

    public CatalogController(ProductService products) {
        this.products = products;
    }

    @GetMapping("/{id}")
    public ProductView get(@PathVariable long id) {
        return products.getPublished(id);
    }
}
