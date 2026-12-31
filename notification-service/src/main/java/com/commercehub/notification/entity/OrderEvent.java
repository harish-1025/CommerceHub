package com.commercehub.notification.entity;

import java.time.Instant;
import java.util.UUID;

public record OrderEvent(int version, UUID eventId, Kind type, UUID orderId,
                         String issuer, UUID accountId, Instant occurredAt) {
    public enum Kind { OrderConfirmed, OrderRefunded }

    public boolean matches(String expectedIssuer, String key) {
        return version == 1 && eventId != null && orderId != null && orderId.toString().equals(key)
                && expectedIssuer.equals(issuer) && accountId != null && type != null && occurredAt != null;
    }
}
