package com.commercehub.product.controller;

import com.commercehub.product.dto.response.CatalogPage;
import com.commercehub.product.dto.response.ProductView;
import com.commercehub.product.service.ProductService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/products")
public class CatalogController {
    private final ProductService products;

    public CatalogController(ProductService products) {
        this.products = products;
    }

    @GetMapping
    public CatalogPage<ProductView> browse(
            @RequestParam(defaultValue = "") @Size(max = 160) String name,
            @RequestParam(required = false) @Size(max = 64) String category,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return products.browse(name, category, page, size);
    }

    @GetMapping("/{id}")
    public ProductView get(@PathVariable long id) {
        return products.getPublished(id);
    }
}
