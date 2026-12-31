package com.commercehub.order.service;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import com.commercehub.order.client.ReservationClient;
import com.commercehub.order.entity.Order;
import com.commercehub.order.entity.OrderStatus;
import com.commercehub.order.exception.DependencyException;
import com.commercehub.order.repository.OrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class ReservationCoordinator {
    private static final Logger log = LoggerFactory.getLogger(ReservationCoordinator.class);
    private static final Duration CHECKOUT_WINDOW = Duration.ofMinutes(10);
    private final OrderRepository orders;
    private final ReservationClient inventory;

    public ReservationCoordinator(OrderRepository orders, ReservationClient inventory) {
        this.orders = orders;
        this.inventory = inventory;
    }

    public Order advance(UUID id) {
        UUID attempt = UUID.randomUUID();
        if (orders.claim(id, attempt)) {
            try {
                reconcile(orders.get(id), attempt);
            } catch (ReservationClient.StockUnavailable rejected) {
                orders.finish(id, attempt, OrderStatus.STOCK_REJECTED, null);
            } catch (DependencyException unavailable) {
                // Inventory may already hold the stock. The next attempt looks up the same reservation first.
                orders.defer(id, attempt);
                log.warn("Reservation outcome pending for order {}: {}", id, unavailable.getMessage());
            }
        }
        return orders.get(id);
    }

    private void reconcile(Order order, UUID attempt) {
        var existing = inventory.lookup(order);
        if (existing.isEmpty() && !order.createdAt().plus(CHECKOUT_WINDOW).isAfter(Instant.now())) {
            orders.finish(order.id(), attempt, OrderStatus.EXPIRED, null);
            return;
        }
        var hold = existing.orElseGet(() -> inventory.reserve(order));
        OrderStatus status = switch (hold.status()) {
            case "ACTIVE" -> hold.expiresAt().isAfter(Instant.now()) ? OrderStatus.AWAITING_PAYMENT : OrderStatus.EXPIRED;
            case "RELEASED", "EXPIRED" -> OrderStatus.EXPIRED;
            default -> throw new DependencyException("Inventory Service");
        };
        orders.finish(order.id(), attempt, status, hold.expiresAt());
    }
}
