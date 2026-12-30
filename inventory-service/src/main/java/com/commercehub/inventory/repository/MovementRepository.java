package com.commercehub.inventory.repository;

import com.commercehub.inventory.entity.StockMovement;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MovementRepository extends JpaRepository<StockMovement, Long> {
    Optional<StockMovement> findByAdjustmentKey(UUID key);
    List<StockMovement> findBySkuOrderByIdDesc(String sku, Pageable page);
}
