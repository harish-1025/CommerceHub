package com.commercehub.order.dto;

import java.math.BigDecimal;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

public record CheckoutRequest(@NotBlank @Pattern(regexp = "[A-Z]{3}") String currency,
                              @NotEmpty @Size(max = 100) List<@NotNull @Valid Item> items) {
    public record Item(@NotNull @Positive Long productId, @NotNull @Positive Integer quantity,
                       @NotNull @Positive @Digits(integer = 12, fraction = 4) BigDecimal unitPrice) {}
}
