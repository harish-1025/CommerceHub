package com.commercehub.inventory.service;

import com.commercehub.inventory.dto.request.ReservationLine;
import com.commercehub.inventory.dto.request.ReservationRequest;
import com.commercehub.inventory.dto.response.ReservationResponse;
import com.commercehub.inventory.entity.Reservation;
import com.commercehub.inventory.entity.StockBalance;
import com.commercehub.inventory.entity.StockMovement;
import com.commercehub.inventory.enums.MovementType;
import com.commercehub.inventory.enums.ReservationStatus;
import com.commercehub.inventory.exception.InventoryConflict;
import com.commercehub.inventory.exception.ReservationExpired;
import com.commercehub.inventory.mapper.InventoryMapper;
import com.commercehub.inventory.repository.MovementRepository;
import com.commercehub.inventory.repository.ReservationRepository;
import com.commercehub.inventory.repository.StockRepository;
import com.commercehub.inventory.security.Actor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.TreeMap;
import java.util.UUID;

@Service
public class ReservationService {
    private final ReservationRepository reservations;
    private final StockRepository stock;
    private final MovementRepository ledger;
    private final InventoryMapper mapper;
    private final Clock clock;
    private final Duration ttl;

    public ReservationService(ReservationRepository reservations, StockRepository stock, MovementRepository ledger,
                              InventoryMapper mapper, Clock clock, @Value("${inventory.reservation-ttl}") Duration ttl) {
        if (ttl.isZero() || ttl.isNegative()) {
            throw new IllegalArgumentException("Reservation TTL must be positive");
        }
        this.reservations = reservations;
        this.stock = stock;
        this.ledger = ledger;
        this.mapper = mapper;
        this.clock = clock;
        this.ttl = ttl;
    }

    @Transactional
    public ReservationResponse reserve(UUID key, ReservationRequest request, Actor actor) {
        Map<String, Integer> items = new TreeMap<>();
        for (ReservationLine line : request.items()) {
            if (items.putIfAbsent(line.sku(), line.quantity()) != null) {
                throw new IllegalArgumentException("Duplicate SKU in reservation");
            }
        }
        String order = request.orderReference().strip();
        int inserted = reservations.claim(key, order, clock.instant().plus(ttl));
        Reservation reservation = reservations.lockById(key)
                .orElseThrow(() -> new InventoryConflict("Order already has a reservation under another key"));
        if (inserted == 0) {
            if (!order.equals(reservation.getOrderReference()) || !items.equals(reservation.getItems())) {
                throw new InventoryConflict("Reservation key already used for another request");
            }
            return mapper.reservation(reservation);
        }
        // Every operation locks the header first, then its SKUs in the same sorted order.
        for (var line : items.entrySet()) {
            StockBalance balance = stock.requireLocked(line.getKey());
            balance.reserve(line.getValue());
            record(balance, MovementType.RESERVE, line.getValue(), reservation, actor);
        }
        if (!reservation.getExpiresAt().isAfter(clock.instant())) {
            throw new InventoryConflict("Reservation deadline elapsed while acquiring stock");
        }
        reservation.addLines(items);
        return mapper.reservation(reservation);
    }

    @Transactional(readOnly = true)
    public ReservationResponse get(UUID id) {
        return mapper.reservation(reservations.findById(id)
                .orElseThrow(() -> new NoSuchElementException("Reservation not found")));
    }

    @Transactional(noRollbackFor = ReservationExpired.class)
    public ReservationResponse commit(UUID id, Actor actor) {
        return transition(id, ReservationStatus.COMMITTED, actor);
    }

    @Transactional(noRollbackFor = ReservationExpired.class)
    public ReservationResponse release(UUID id, Actor actor) {
        return transition(id, ReservationStatus.RELEASED, actor);
    }

    private ReservationResponse transition(UUID id, ReservationStatus target, Actor actor) {
        Reservation reservation = reservations.lockById(id)
                .orElseThrow(() -> new NoSuchElementException("Reservation not found"));
        if (reservation.getStatus() == target) {
            return mapper.reservation(reservation);
        }
        if (reservation.getStatus() != ReservationStatus.ACTIVE) {
            throw new InventoryConflict("Reservation already " + reservation.getStatus());
        }
        if (!reservation.getExpiresAt().isAfter(clock.instant())) {
            finish(reservation, ReservationStatus.EXPIRED, Actor.expiryWorker());
            // Commit the expiry and its movements even though this command must return a conflict.
            throw new ReservationExpired();
        }
        finish(reservation, target, actor);
        return mapper.reservation(reservation);
    }

    @Transactional
    public boolean expireNext() {
        var due = reservations.lockNextDue(clock.instant());
        due.ifPresent(reservation -> finish(reservation, ReservationStatus.EXPIRED, Actor.expiryWorker()));
        return due.isPresent();
    }

    private void finish(Reservation reservation, ReservationStatus outcome, Actor actor) {
        MovementType movement = switch (outcome) {
            case COMMITTED -> MovementType.COMMIT;
            case RELEASED -> MovementType.RELEASE;
            case EXPIRED -> MovementType.EXPIRE;
            case ACTIVE -> throw new IllegalArgumentException("A terminal status is required");
        };
        for (var line : new TreeMap<>(reservation.getItems()).entrySet()) {
            StockBalance balance = stock.requireLocked(line.getKey());
            if (outcome == ReservationStatus.COMMITTED) {
                balance.commit(line.getValue());
            } else {
                balance.release(line.getValue());
            }
            record(balance, movement, line.getValue(), reservation, actor);
        }
        reservation.finish(outcome);
    }

    private void record(StockBalance balance, MovementType type, int quantity, Reservation reservation, Actor actor) {
        ledger.save(new StockMovement(balance, type, quantity, null, reservation.getId(),
                reservation.getOrderReference(), actor, clock.instant()));
    }
}
