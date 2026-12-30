package com.commercehub.product.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record CreateProductRequest(
        @NotBlank @Pattern(regexp = "[A-Z0-9][A-Z0-9._-]{0,63}") String sku,
        @NotNull @Valid ProductDetails details) {
}
