package com.commercehub.cart.controller;

import java.util.UUID;

import com.commercehub.cart.dto.CartResponse;
import com.commercehub.cart.entity.CartOwner;
import com.commercehub.cart.service.CartService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/internal/v1/checkout-carts")
public class CheckoutCartController {
    private final CartService carts;

    public CheckoutCartController(CartService carts) {
        this.carts = carts;
    }

    @GetMapping("/{accountId}")
    public CartResponse snapshot(@AuthenticationPrincipal Jwt serviceToken, @PathVariable UUID accountId) {
        return carts.read(new CartOwner(serviceToken.getIssuer().toString(), accountId.toString()));
    }
}
