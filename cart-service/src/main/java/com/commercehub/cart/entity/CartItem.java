package com.commercehub.cart.entity;

import java.math.BigDecimal;

public record CartItem(long productId, String sku, String name, int quantity, BigDecimal unitPrice, String currency) {
    public BigDecimal lineTotal() {
        return unitPrice.multiply(BigDecimal.valueOf(quantity));
    }
}
