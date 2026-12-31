package com.commercehub.cart.service;

import com.commercehub.cart.client.CatalogClient;
import com.commercehub.cart.client.InventoryClient;
import com.commercehub.cart.dto.CartResponse;
import com.commercehub.cart.entity.CartItem;
import com.commercehub.cart.entity.CartOwner;
import com.commercehub.cart.exception.CartConflictException;
import com.commercehub.cart.repository.CartRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class CartService {
    private final CartRepository carts;
    private final CatalogClient catalog;
    private final InventoryClient inventory;
    private final TransactionTemplate transactions;

    public CartService(CartRepository carts, CatalogClient catalog, InventoryClient inventory, TransactionTemplate transactions) {
        this.carts = carts;
        this.catalog = catalog;
        this.inventory = inventory;
        this.transactions = transactions;
    }

    public CartResponse read(CartOwner owner) {
        return CartResponse.from(carts.items(owner));
    }

    public CartResponse setQuantity(CartOwner owner, long productId, int quantity) {
        var product = catalog.publishedProduct(productId);
        inventory.requireAvailable(product.sku(), quantity);
        var item = new CartItem(productId, product.sku(), product.name(), quantity, product.price(), product.currency());

        // Acquire the shopper's lock only after both network calls have completed.
        return transactions.execute(transaction -> {
            long id = carts.createAndLock(owner);
            if (carts.containsOtherCurrency(id, item)) {
                throw new CartConflictException("All items in a cart must use the same currency");
            }
            carts.save(id, item);
            return read(owner);
        });
    }

    @Transactional
    public void remove(CartOwner owner, long productId) {
        carts.lockExisting(owner).ifPresent(id -> carts.remove(id, productId));
    }

    @Transactional
    public void clear(CartOwner owner) {
        carts.lockExisting(owner).ifPresent(carts::clear);
    }
}
