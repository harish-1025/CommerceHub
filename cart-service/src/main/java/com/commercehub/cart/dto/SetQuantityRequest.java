package com.commercehub.cart.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record SetQuantityRequest(@NotNull @Positive Integer quantity) {}
