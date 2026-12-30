package com.commercehub.inventory.dto.request;

import jakarta.validation.constraints.Positive;

public record StockSetup(@Positive long productId) {
}
