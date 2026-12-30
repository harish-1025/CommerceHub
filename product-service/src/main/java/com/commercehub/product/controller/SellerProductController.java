package com.commercehub.product.controller;

import com.commercehub.product.dto.request.CreateProductRequest;
import com.commercehub.product.dto.request.ProductDetails;
import com.commercehub.product.dto.response.ProductView;
import com.commercehub.product.security.SellerIdentity;
import com.commercehub.product.service.ProductService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@RequestMapping("/api/v1/seller/products")
public class SellerProductController {
    private final ProductService products;

    public SellerProductController(ProductService products) {
        this.products = products;
    }

    @PostMapping
    public ResponseEntity<ProductView> create(@AuthenticationPrincipal Jwt jwt,
                                              @RequestBody @Valid CreateProductRequest request) {
        ProductView product = products.create(SellerIdentity.from(jwt), request);
        var location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}")
                .buildAndExpand(product.id()).toUri();
        return ResponseEntity.created(location).body(product);
    }

    @GetMapping("/{id}")
    public ProductView get(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        return products.getOwned(SellerIdentity.from(jwt), id);
    }

    @PutMapping("/{id}")
    public ProductView update(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
                              @RequestBody @Valid ProductDetails details) {
        return products.update(SellerIdentity.from(jwt), id, details);
    }

    @PutMapping("/{id}/publication")
    public ProductView publish(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        return products.publish(SellerIdentity.from(jwt), id);
    }
}
