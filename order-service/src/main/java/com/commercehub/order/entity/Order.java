package com.commercehub.order.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record Order(UUID id, OrderStatus status, Instant createdAt, Instant reservationExpiresAt,
                    String currency, BigDecimal subtotal, List<OrderItem> items) {}
