package com.commercehub.inventory.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record ReservationRequest(@NotBlank @Size(max = 128) String orderReference,
                                 @NotEmpty @Size(max = 100) List<@NotNull @Valid ReservationLine> items) {
}
