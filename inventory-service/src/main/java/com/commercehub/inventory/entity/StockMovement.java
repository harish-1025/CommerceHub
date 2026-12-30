package com.commercehub.inventory.entity;

import com.commercehub.inventory.enums.MovementType;
import com.commercehub.inventory.security.Actor;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Entity
@Table(name = "stock_movements", indexes = @Index(name = "idx_movements_sku_id", columnList = "sku,id"))
public class StockMovement {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 64)
    private String sku;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MovementType type;

    @Column(unique = true)
    private UUID adjustmentKey;

    private UUID reservationId;
    private int quantity;
    private long onHandAfter;
    private long reservedAfter;

    @Column(nullable = false, length = 200)
    private String reason;

    @Column(nullable = false)
    private String issuer;

    @Column(nullable = false)
    private String subject;

    @Column(nullable = false)
    private Instant recordedAt;

    protected StockMovement() {
    }

    public StockMovement(StockBalance balance, MovementType type, int quantity, UUID adjustmentKey,
                         UUID reservationId, String reason, Actor actor, Instant now) {
        this.sku = balance.getSku();
        this.onHandAfter = balance.getOnHand();
        this.reservedAfter = balance.getReserved();
        this.type = type;
        this.quantity = quantity;
        this.adjustmentKey = adjustmentKey;
        this.reservationId = reservationId;
        this.reason = reason;
        this.issuer = actor.issuer();
        this.subject = actor.subject();
        // Match PostgreSQL timestamp precision on both first delivery and receipt replay.
        this.recordedAt = now.truncatedTo(ChronoUnit.MICROS);
    }

    public Long getId() {
        return id;
    }

    public String getSku() {
        return sku;
    }

    public MovementType getType() {
        return type;
    }

    public int getQuantity() {
        return quantity;
    }

    public UUID getAdjustmentKey() {
        return adjustmentKey;
    }

    public UUID getReservationId() {
        return reservationId;
    }

    public String getReason() {
        return reason;
    }

    public String getIssuer() {
        return issuer;
    }

    public String getSubject() {
        return subject;
    }

    public long getOnHandAfter() {
        return onHandAfter;
    }

    public long getReservedAfter() {
        return reservedAfter;
    }

    public Instant getRecordedAt() {
        return recordedAt;
    }

}
