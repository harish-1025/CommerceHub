package com.commercehub.inventory.entity;

import com.commercehub.inventory.exception.InventoryConflict;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Check;

@Entity
@Table(name = "stock_balance")
@Check(constraints = "reserved >= 0 AND on_hand >= reserved")
public class StockBalance {
    @Id
    @Column(length = 64)
    private String sku;

    @Column(nullable = false, unique = true, updatable = false)
    private long productId;

    @Column(nullable = false)
    private long onHand;

    @Column(nullable = false)
    private long reserved;

    protected StockBalance() {
    }

    public void adjust(int delta) {
        if (delta > 0 && onHand > Long.MAX_VALUE - delta) {
            throw new InventoryConflict("Stock balance exceeds supported quantity");
        }
        if (onHand + delta < reserved) {
            throw new InventoryConflict("Adjustment exceeds available stock for " + sku);
        }
        onHand += delta;
    }

    public void reserve(int quantity) {
        if (getAvailable() < quantity) {
            throw new InventoryConflict("Insufficient stock for " + sku);
        }
        reserved += quantity;
    }

    public void release(int quantity) {
        reserved -= quantity;
    }

    public void commit(int quantity) {
        reserved -= quantity;
        onHand -= quantity;
    }

    public String getSku() {
        return sku;
    }

    public long getProductId() {
        return productId;
    }

    public long getOnHand() {
        return onHand;
    }

    public long getReserved() {
        return reserved;
    }

    public long getAvailable() {
        return onHand - reserved;
    }

}
