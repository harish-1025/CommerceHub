package com.commercehub.inventory.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

public record ReservationLine(@NotBlank @Pattern(regexp = "[A-Z0-9][A-Z0-9._-]{0,63}") String sku,
                              @Positive int quantity) {
}
