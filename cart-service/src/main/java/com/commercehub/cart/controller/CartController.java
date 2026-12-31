package com.commercehub.cart.controller;

import com.commercehub.cart.dto.CartResponse;
import com.commercehub.cart.dto.SetQuantityRequest;
import com.commercehub.cart.entity.CartOwner;
import com.commercehub.cart.service.CartService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/cart")
public class CartController {
    private final CartService carts;

    public CartController(CartService carts) {
        this.carts = carts;
    }

    @GetMapping
    public CartResponse read(@AuthenticationPrincipal Jwt token) {
        return carts.read(owner(token));
    }

    @PutMapping("/items/{productId}")
    public CartResponse setQuantity(@AuthenticationPrincipal Jwt token, @PathVariable @Positive long productId,
                                    @Valid @RequestBody SetQuantityRequest request) {
        return carts.setQuantity(owner(token), productId, request.quantity());
    }

    @DeleteMapping("/items/{productId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@AuthenticationPrincipal Jwt token, @PathVariable @Positive long productId) {
        carts.remove(owner(token), productId);
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clear(@AuthenticationPrincipal Jwt token) {
        carts.clear(owner(token));
    }

    private CartOwner owner(Jwt token) {
        return new CartOwner(token.getIssuer().toString(), token.getSubject());
    }
}
