package com.commercehub.inventory.repository;

import com.commercehub.inventory.entity.StockBalance;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.util.NoSuchElementException;
import java.util.Optional;

public interface StockRepository extends JpaRepository<StockBalance, String> {
    @Transactional
    @Modifying
    @Query(value = """
            INSERT INTO stock_balance (sku, product_id, on_hand, reserved)
            VALUES (:sku, :productId, 0, 0) ON CONFLICT DO NOTHING
            """, nativeQuery = true)
    int initialize(String sku, long productId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from StockBalance s where s.sku = :sku")
    Optional<StockBalance> lockBySku(String sku);

    default StockBalance requireLocked(String sku) {
        return lockBySku(sku).orElseThrow(() -> new NoSuchElementException("Unknown SKU: " + sku));
    }
}
