package com.commercehub.inventory.dto.response;

import com.commercehub.inventory.enums.MovementType;
import java.time.Instant;
import java.util.UUID;

public record MovementResponse(long id, String sku, MovementType type, int quantity, UUID adjustmentKey,
                               UUID reservationId, long onHandAfter, long reservedAfter, String reason,
                               String issuer, String subject, Instant recordedAt) {
}
