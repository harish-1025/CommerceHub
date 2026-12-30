package com.commercehub.inventory.repository;

import com.commercehub.inventory.entity.Reservation;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface ReservationRepository extends JpaRepository<Reservation, UUID> {
    @Modifying
    @Query(value = """
            INSERT INTO reservations (id, order_reference, status, expires_at)
            VALUES (:id, :orderReference, 'ACTIVE', :expiresAt) ON CONFLICT DO NOTHING
            """, nativeQuery = true)
    int claim(UUID id, String orderReference, Instant expiresAt);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Reservation r where r.id = :id")
    Optional<Reservation> lockById(UUID id);

    @Query(value = """
            SELECT * FROM reservations WHERE status = 'ACTIVE' AND expires_at <= :now
            ORDER BY expires_at, id LIMIT 1 FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<Reservation> lockNextDue(Instant now);
}
