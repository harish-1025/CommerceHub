package com.commercehub.cart.dto;

import java.math.BigDecimal;
import java.util.List;

import com.commercehub.cart.entity.CartItem;

public record CartResponse(List<Line> items, BigDecimal subtotal, String currency) {
    public record Line(long productId, String sku, String name, int quantity, BigDecimal unitPrice,
                       String currency, BigDecimal lineTotal) {}

    public static CartResponse from(List<CartItem> items) {
        var lines = items.stream().map(item -> new Line(item.productId(), item.sku(), item.name(),
                item.quantity(), item.unitPrice(), item.currency(), item.lineTotal())).toList();
        var subtotal = lines.stream().map(Line::lineTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new CartResponse(lines, subtotal, items.isEmpty() ? null : items.getFirst().currency());
    }
}
