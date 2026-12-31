package com.commercehub.order.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import com.commercehub.order.client.ReservationClient;
import com.commercehub.order.entity.*;
import com.commercehub.order.repository.OrderRepository;
import com.commercehub.order.exception.CheckoutConflict;
import com.commercehub.order.exception.DependencyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class OrderPaymentService {
    public enum Signal { CAPTURED, UNPAID, REFUNDED }
    public record Quote(UUID id, BigDecimal total, String currency, Instant expiresAt, OrderStatus status) {}

    private final OrderRepository orders;
    private final ReservationClient inventory;

    public OrderPaymentService(OrderRepository orders, ReservationClient inventory) {
        this.orders = orders;
        this.inventory = inventory;
    }

    private Order owned(Shopper shopper, UUID id) {
        return orders.owned(shopper, id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    public Quote quote(Shopper shopper, UUID id) {
        var order = owned(shopper, id);
        return new Quote(id, order.subtotal(), order.currency(), order.reservationExpiresAt(), order.status());
    }

    public OrderStatus settle(Shopper shopper, UUID id, Signal signal, BigDecimal amount, String currency) {
        var order = owned(shopper, id);
        if (!order.currency().equals(currency) || order.subtotal().compareTo(amount) != 0) {
            throw new CheckoutConflict("Payment amount or currency differs from the order");
        }
        var status = order.status();
        if (signal == Signal.REFUNDED) {
            if (status != OrderStatus.REFUND_PENDING && status != OrderStatus.REFUNDED) {
                throw new CheckoutConflict("Order has no pending refund");
            }
            orders.storePaymentOutcome(id, OrderStatus.REFUNDED);
        } else if (status == OrderStatus.AWAITING_PAYMENT || status == OrderStatus.EXPIRED
                || (status == OrderStatus.PAYMENT_CANCELLED && signal == Signal.CAPTURED)) {
            boolean captured = signal == Signal.CAPTURED;
            // A previous commit may have succeeded before its response was lost, even if local time passed expiry.
            var hold = inventory.settle(order, captured);
            OrderStatus outcome = switch (hold.status()) {
                case "COMMITTED" -> {
                    if (!captured) throw new CheckoutConflict("Committed stock requires payment reconciliation");
                    yield OrderStatus.CONFIRMED;
                }
                case "EXPIRED", "RELEASED" -> captured ? OrderStatus.REFUND_PENDING : OrderStatus.PAYMENT_CANCELLED;
                default -> throw new DependencyException("Inventory Service");
            };
            orders.storePaymentOutcome(id, outcome);
        }
        return orders.get(id).status();
    }
}
