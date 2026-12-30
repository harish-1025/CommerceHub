package com.commercehub.inventory.dto.response;

import com.commercehub.inventory.enums.ReservationStatus;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record ReservationResponse(UUID id, String orderReference, ReservationStatus status,
                                  Instant expiresAt, Map<String, Integer> items) {
}
