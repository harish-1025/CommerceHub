package com.commercehub.order.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.commercehub.order.client.CartClient;
import com.commercehub.order.client.CatalogClient;
import com.commercehub.order.dto.CheckoutRequest;
import com.commercehub.order.entity.OrderItem;
import com.commercehub.order.entity.Shopper;
import com.commercehub.order.exception.CheckoutConflict;
import com.commercehub.order.exception.UnsupportedCheckoutCurrency;
import org.springframework.stereotype.Service;

@Service
public class CheckoutPricing {
    private static final Set<String> PAYABLE_CURRENCIES = Set.of("INR", "USD");
    private final CartClient carts;
    private final CatalogClient catalog;

    public CheckoutPricing(CartClient carts, CatalogClient catalog) {
        this.carts = carts;
        this.catalog = catalog;
    }

    public List<OrderItem> price(Shopper owner, String currency, Map<Long, CheckoutRequest.Item> confirmed) {
        var cart = carts.snapshot(owner.subject());
        if (!currency.equals(cart.currency()) || cart.items().size() != confirmed.size()) {
            throw changed();
        }
        if (!PAYABLE_CURRENCIES.contains(cart.currency())) {
            throw new UnsupportedCheckoutCurrency(currency);
        }
        var remaining = new HashMap<>(confirmed);
        var lines = new ArrayList<OrderItem>();
        for (var line : cart.items()) {
            var accepted = remaining.remove(line.productId());
            if (accepted == null || accepted.quantity() != line.quantity() || accepted.unitPrice().compareTo(line.unitPrice()) != 0) {
                throw changed();
            }
            var product = catalog.publishedProduct(line.productId());
            if (!currency.equals(product.currency()) || !line.sku().equals(product.sku())
                    || product.price().compareTo(accepted.unitPrice()) != 0) {
                throw new CheckoutConflict("Product " + line.productId() + " changed. Refresh the cart item and confirm its current price.");
            }
            lines.add(new OrderItem(product.id(), product.sku(), product.name(), line.quantity(), product.price()));
        }
        return lines;
    }

    private CheckoutConflict changed() {
        return new CheckoutConflict("The cart differs from the confirmed items. Review the cart and confirm again.");
    }
}
