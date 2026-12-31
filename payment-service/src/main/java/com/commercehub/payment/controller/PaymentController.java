package com.commercehub.payment.controller;

import java.net.URI;
import java.util.UUID;
import com.commercehub.payment.dto.PaymentView;
import com.commercehub.payment.entity.PaymentState;
import com.commercehub.payment.service.PaymentService;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/payments/orders/{orderId}")
public class PaymentController {
    private final PaymentService payments;
    public PaymentController(PaymentService payments) { this.payments = payments; }

    @PostMapping
    public ResponseEntity<PaymentView> start(@PathVariable UUID orderId, @AuthenticationPrincipal Jwt token) {
        var view = payments.start(orderId, token.getIssuer().toString(), token.getSubject());
        return ResponseEntity.status(view.state() == PaymentState.CREATING ? HttpStatus.ACCEPTED : HttpStatus.OK)
                .location(URI.create("/api/v1/payments/orders/" + orderId)).body(view);
    }

    @GetMapping
    public PaymentView read(@PathVariable UUID orderId, @AuthenticationPrincipal Jwt token) {
        return payments.read(orderId, token.getIssuer().toString(), token.getSubject());
    }
}
