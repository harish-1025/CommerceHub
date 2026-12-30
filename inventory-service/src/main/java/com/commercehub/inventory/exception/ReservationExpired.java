package com.commercehub.inventory.exception;

public class ReservationExpired extends InventoryConflict {
    public ReservationExpired() {
        super("Reservation has expired");
    }
}
