package com.commercehub.order.entity;

import java.math.BigDecimal;

public record OrderItem(long productId, String sku, String name, int quantity, BigDecimal unitPrice) {
    public BigDecimal lineTotal() {
        return unitPrice.multiply(BigDecimal.valueOf(quantity));
    }
}
