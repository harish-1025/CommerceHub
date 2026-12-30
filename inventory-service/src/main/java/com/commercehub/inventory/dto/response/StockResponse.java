package com.commercehub.inventory.dto.response;

public record StockResponse(String sku, long productId, long onHand, long reserved, long available) {
}
