package com.commercehub.order.controller;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import com.commercehub.order.entity.Shopper;
import com.commercehub.order.service.OrderPaymentService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/internal/v1/payment-orders/{id}")
public class OrderPaymentController {
    public record Settlement(@NotNull OrderPaymentService.Signal signal, @NotNull @Positive BigDecimal amount,
                             @NotBlank String currency) {}
    private final OrderPaymentService payments;

    public OrderPaymentController(OrderPaymentService payments) {
        this.payments = payments;
    }

    @GetMapping
    public OrderPaymentService.Quote quote(@AuthenticationPrincipal Jwt service, @PathVariable UUID id, @RequestParam UUID accountId) {
        return payments.quote(new Shopper(service.getIssuer().toString(), accountId.toString()), id);
    }

    @PutMapping
    public Map<String, String> settle(@AuthenticationPrincipal Jwt service, @PathVariable UUID id, @RequestParam UUID accountId,
                                     @Valid @RequestBody Settlement request) {
        var owner = new Shopper(service.getIssuer().toString(), accountId.toString());
        var status = payments.settle(owner, id, request.signal(), request.amount(), request.currency());
        return Map.of("status", status.name());
    }
}
