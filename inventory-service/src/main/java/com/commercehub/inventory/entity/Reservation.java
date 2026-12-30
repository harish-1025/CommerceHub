package com.commercehub.inventory.entity;

import com.commercehub.inventory.enums.ReservationStatus;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "reservations", indexes = @Index(name = "idx_reservation_due", columnList = "status,expires_at"))
public class Reservation {
    @Id
    private UUID id;

    @Column(unique = true, nullable = false, updatable = false, length = 128)
    private String orderReference;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ReservationStatus status;

    @Column(nullable = false, updatable = false)
    private Instant expiresAt;

    @ElementCollection
    @CollectionTable(name = "reservation_lines", joinColumns = @JoinColumn(name = "reservation_id"))
    @MapKeyColumn(name = "sku", length = 64)
    @Column(name = "quantity", nullable = false)
    private Map<String, Integer> items = new HashMap<>();

    protected Reservation() {
    }

    public void addLines(Map<String, Integer> lines) {
        items.putAll(lines);
    }

    public void finish(ReservationStatus outcome) {
        if (status != ReservationStatus.ACTIVE || outcome == ReservationStatus.ACTIVE) {
            throw new IllegalStateException("Invalid reservation transition");
        }
        status = outcome;
    }

    public UUID getId() {
        return id;
    }

    public String getOrderReference() {
        return orderReference;
    }

    public ReservationStatus getStatus() {
        return status;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Map<String, Integer> getItems() {
        return Map.copyOf(items);
    }

}
