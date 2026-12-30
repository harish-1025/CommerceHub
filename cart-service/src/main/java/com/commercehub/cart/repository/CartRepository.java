package com.commercehub.cart.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

import com.commercehub.cart.entity.CartItem;
import com.commercehub.cart.entity.CartOwner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class CartRepository {
    private final JdbcClient jdbc;

    public CartRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<CartItem> items(CartOwner owner) {
        return jdbc.sql("""
                SELECT i.product_id, i.sku, i.name, i.quantity, i.unit_price, i.currency
                FROM cart_items i JOIN carts c ON c.id = i.cart_id
                WHERE c.issuer = ? AND c.subject = ? ORDER BY i.product_id
                """).params(owner.issuer(), owner.subject()).query(this::mapItem).list();
    }

    public long createAndLock(CartOwner owner) {
        jdbc.sql("INSERT INTO carts (issuer, subject) VALUES (?, ?) ON CONFLICT (issuer, subject) DO NOTHING")
                .params(owner.issuer(), owner.subject()).update();
        return lockExisting(owner).orElseThrow();
    }

    public Optional<Long> lockExisting(CartOwner owner) {
        return jdbc.sql("SELECT id FROM carts WHERE issuer = ? AND subject = ? FOR UPDATE")
                .params(owner.issuer(), owner.subject()).query(Long.class).optional();
    }

    public boolean containsOtherCurrency(long cartId, CartItem item) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM cart_items WHERE cart_id = ? AND product_id <> ? AND currency <> ?)
                """).params(cartId, item.productId(), item.currency()).query(Boolean.class).single();
    }

    public void save(long cartId, CartItem item) {
        jdbc.sql("""
                INSERT INTO cart_items (cart_id, product_id, sku, name, quantity, unit_price, currency)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (cart_id, product_id) DO UPDATE SET
                    sku = EXCLUDED.sku, name = EXCLUDED.name, quantity = EXCLUDED.quantity,
                    unit_price = EXCLUDED.unit_price, currency = EXCLUDED.currency
                """).params(cartId, item.productId(), item.sku(), item.name(), item.quantity(),
                        item.unitPrice(), item.currency()).update();
    }

    public void remove(long cartId, long productId) {
        jdbc.sql("DELETE FROM cart_items WHERE cart_id = ? AND product_id = ?").params(cartId, productId).update();
    }

    public void clear(long cartId) {
        jdbc.sql("DELETE FROM cart_items WHERE cart_id = ?").param(cartId).update();
    }

    private CartItem mapItem(ResultSet row, int index) throws SQLException {
        return new CartItem(row.getLong("product_id"), row.getString("sku"), row.getString("name"),
                row.getInt("quantity"), row.getBigDecimal("unit_price"), row.getString("currency"));
    }
}
