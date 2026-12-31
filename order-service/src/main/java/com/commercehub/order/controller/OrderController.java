package com.commercehub.order.controller;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import com.commercehub.order.dto.CheckoutRequest;
import com.commercehub.order.dto.OrderSummary;
import com.commercehub.order.entity.Order;
import com.commercehub.order.entity.Shopper;
import com.commercehub.order.service.OrderService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/orders")
public class OrderController {
    private final OrderService orders;

    public OrderController(OrderService orders) {
        this.orders = orders;
    }

    @PostMapping("/checkout")
    public ResponseEntity<Order> checkout(@AuthenticationPrincipal Jwt token, @RequestHeader("Idempotency-Key") UUID key,
                                          @Valid @RequestBody CheckoutRequest request) {
        var result = orders.checkout(owner(token), key, request);
        var order = result.order();
        var status = switch (order.status()) {
            case PENDING_RESERVATION -> HttpStatus.ACCEPTED;
            case CONFIRMED -> HttpStatus.OK;
            case STOCK_REJECTED, EXPIRED, PAYMENT_CANCELLED, REFUND_PENDING, REFUNDED -> HttpStatus.CONFLICT;
            case AWAITING_PAYMENT -> result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        };
        return ResponseEntity.status(status).location(URI.create("/api/v1/orders/" + order.id())).body(order);
    }

    @GetMapping("/{id}")
    public ResponseEntity<Order> read(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
        return ResponseEntity.of(orders.read(owner(token), id));
    }

    @GetMapping
    public List<OrderSummary> list(@AuthenticationPrincipal Jwt token,
                                   @RequestParam(defaultValue = "0") @Min(0) int page,
                                   @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return orders.list(owner(token), page, size);
    }

    private Shopper owner(Jwt token) {
        return new Shopper(token.getIssuer().toString(), token.getSubject());
    }
}
