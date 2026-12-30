package com.commercehub.inventory.mapper;

import com.commercehub.inventory.dto.response.MovementResponse;
import com.commercehub.inventory.dto.response.StockResponse;
import com.commercehub.inventory.dto.response.ReservationResponse;
import com.commercehub.inventory.entity.Reservation;
import com.commercehub.inventory.entity.StockBalance;
import com.commercehub.inventory.entity.StockMovement;
import org.springframework.stereotype.Component;

@Component
public class InventoryMapper {
    public ReservationResponse reservation(Reservation reservation) {
        return new ReservationResponse(reservation.getId(), reservation.getOrderReference(), reservation.getStatus(),
                reservation.getExpiresAt(), reservation.getItems());
    }

    public StockResponse stock(StockBalance balance) {
        return new StockResponse(balance.getSku(), balance.getProductId(), balance.getOnHand(),
                balance.getReserved(), balance.getAvailable());
    }

    public MovementResponse movement(StockMovement movement) {
        return new MovementResponse(movement.getId(), movement.getSku(), movement.getType(), movement.getQuantity(),
                movement.getAdjustmentKey(), movement.getReservationId(), movement.getOnHandAfter(),
                movement.getReservedAfter(), movement.getReason(), movement.getIssuer(), movement.getSubject(),
                movement.getRecordedAt());
    }
}
