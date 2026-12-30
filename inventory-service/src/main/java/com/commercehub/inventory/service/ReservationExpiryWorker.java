package com.commercehub.inventory.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "inventory.expiry-enabled", havingValue = "true", matchIfMissing = true)
public class ReservationExpiryWorker {
    private final ReservationService reservations;

    public ReservationExpiryWorker(ReservationService reservations) {
        this.reservations = reservations;
    }

    @Scheduled(fixedDelayString = "${inventory.expiry-delay}")
    public void expireDueReservations() {
        for (int count = 0; count < 100; count++) {
            if (!reservations.expireNext()) {
                return;
            }
        }
    }
}
