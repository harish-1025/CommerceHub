package com.commercehub.notification.entity;

import java.util.UUID;

public record Delivery(UUID eventId, UUID orderId, OrderEvent.Kind kind, UUID accountId, UUID lease) {}
