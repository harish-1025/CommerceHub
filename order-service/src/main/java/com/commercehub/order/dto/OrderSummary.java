package com.commercehub.order.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.commercehub.order.entity.OrderStatus;

public record OrderSummary(UUID id, OrderStatus status, Instant createdAt, Instant reservationExpiresAt,
                           String currency, BigDecimal subtotal) {}
