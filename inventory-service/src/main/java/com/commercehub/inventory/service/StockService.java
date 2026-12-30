package com.commercehub.inventory.service;

import com.commercehub.inventory.client.ProductCatalogClient;
import com.commercehub.inventory.dto.request.AdjustmentRequest;
import com.commercehub.inventory.dto.response.AvailabilityResponse;
import com.commercehub.inventory.dto.response.MovementResponse;
import com.commercehub.inventory.dto.response.StockResponse;
import com.commercehub.inventory.entity.StockBalance;
import com.commercehub.inventory.entity.StockMovement;
import com.commercehub.inventory.enums.MovementType;
import com.commercehub.inventory.exception.InventoryConflict;
import com.commercehub.inventory.mapper.InventoryMapper;
import com.commercehub.inventory.repository.MovementRepository;
import com.commercehub.inventory.repository.StockRepository;
import com.commercehub.inventory.security.Actor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

@Service
public class StockService {
    private final StockRepository stock;
    private final MovementRepository movements;
    private final ProductCatalogClient catalog;
    private final InventoryMapper mapper;
    private final Clock clock;

    public StockService(StockRepository stock, MovementRepository movements, ProductCatalogClient catalog,
                        InventoryMapper mapper, Clock clock) {
        this.stock = stock;
        this.movements = movements;
        this.catalog = catalog;
        this.mapper = mapper;
        this.clock = clock;
    }

    public StockResponse initialize(String sku, long productId) {
        var existing = stock.findById(sku);
        if (existing.isEmpty()) {
            // Verify before opening the insert transaction. Duplicate setup never resets balances.
            catalog.verify(productId, sku);
            stock.initialize(sku, productId);
            existing = stock.findById(sku);
        }
        StockBalance balance = existing.orElseThrow(() -> new InventoryConflict("Product already bound to a SKU"));
        if (balance.getProductId() != productId) {
            throw new InventoryConflict("SKU already bound to another product");
        }
        return mapper.stock(balance);
    }

    @Transactional(readOnly = true)
    public AvailabilityResponse availability(String sku) {
        StockBalance balance = stock.findById(sku).orElseThrow(() -> new NoSuchElementException("Unknown SKU"));
        return new AvailabilityResponse(sku, balance.getAvailable());
    }

    @Transactional
    public MovementResponse adjust(String sku, UUID key, AdjustmentRequest request, Actor actor) {
        int delta = request.delta();
        if (delta == 0) {
            throw new IllegalArgumentException("Adjustment must be nonzero");
        }
        String reason = request.reason().strip();
        StockBalance balance = stock.requireLocked(sku);
        var previous = movements.findByAdjustmentKey(key);
        if (previous.isPresent()) {
            StockMovement entry = previous.get();
            if (sku.equals(entry.getSku()) && delta == entry.getQuantity() && reason.equals(entry.getReason())
                    && actor.issuer().equals(entry.getIssuer()) && actor.subject().equals(entry.getSubject())) {
                return mapper.movement(entry);
            }
            throw new InventoryConflict("Adjustment key already used for another request");
        }
        balance.adjust(delta);
        StockMovement entry = new StockMovement(balance, MovementType.ADJUST, delta, key, null,
                reason, actor, clock.instant());
        return mapper.movement(movements.saveAndFlush(entry));
    }

    @Transactional(readOnly = true)
    public List<MovementResponse> history(String sku, int page, int size) {
        if (!stock.existsById(sku)) {
            throw new NoSuchElementException("Unknown SKU");
        }
        return movements.findBySkuOrderByIdDesc(sku, PageRequest.of(page, size)).stream()
                .map(mapper::movement).toList();
    }
}
