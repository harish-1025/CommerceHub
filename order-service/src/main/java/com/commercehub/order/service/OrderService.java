package com.commercehub.order.service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.commercehub.order.dto.CheckoutRequest;
import com.commercehub.order.dto.OrderSummary;
import com.commercehub.order.entity.*;
import com.commercehub.order.exception.CheckoutConflict;
import com.commercehub.order.repository.OrderRepository;
import org.springframework.stereotype.Service;

@Service
public class OrderService {
    public record CheckoutResult(Order order, boolean created) {}

    private final OrderRepository orders;
    private final CheckoutPricing pricing;
    private final ReservationCoordinator reservations;

    public OrderService(OrderRepository orders, CheckoutPricing pricing, ReservationCoordinator reservations) {
        this.orders = orders;
        this.pricing = pricing;
        this.reservations = reservations;
    }

    public CheckoutResult checkout(Shopper owner, UUID key, CheckoutRequest request) {
        var confirmed = new HashMap<Long, CheckoutRequest.Item>();
        for (var item : request.items()) {
            if (confirmed.putIfAbsent(item.productId(), item) != null) {
                throw new CheckoutConflict("Confirm each product only once");
            }
        }
        var newId = UUID.randomUUID();
        var order = orders.byKey(owner, key).orElseGet(() -> {
            var lines = pricing.price(owner, request.currency(), confirmed);
            return orders.create(owner, key, newId, request.currency(), lines);
        });
        verifyReplay(order, request.currency(), confirmed);
        if (order.status() == OrderStatus.PENDING_RESERVATION) {
            order = reservations.advance(order.id());
        }
        return new CheckoutResult(order, newId.equals(order.id()));
    }

    private void verifyReplay(Order order, String currency, Map<Long, CheckoutRequest.Item> confirmed) {
        if (!order.currency().equals(currency) || order.items().size() != confirmed.size()
                || order.items().stream().anyMatch(item -> !matches(item, confirmed.get(item.productId())))) {
            throw new CheckoutConflict("This checkout key already belongs to a different confirmation");
        }
    }

    private boolean matches(OrderItem saved, CheckoutRequest.Item confirmed) {
        return confirmed != null && saved.quantity() == confirmed.quantity()
                && saved.unitPrice().compareTo(confirmed.unitPrice()) == 0;
    }

    public Optional<Order> read(Shopper owner, UUID id) {
        return orders.owned(owner, id);
    }

    public List<OrderSummary> list(Shopper owner, int page, int size) {
        return orders.list(owner, page, size);
    }
}
