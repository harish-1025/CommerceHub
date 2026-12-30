package com.commercehub.inventory.controller;

import com.commercehub.inventory.dto.request.ReservationRequest;
import com.commercehub.inventory.dto.response.ReservationResponse;
import com.commercehub.inventory.security.Actor;
import com.commercehub.inventory.service.ReservationService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/internal/v1/reservations")
public class ReservationController {
    private final ReservationService reservations;

    public ReservationController(ReservationService reservations) {
        this.reservations = reservations;
    }

    @PostMapping
    public ReservationResponse reserve(@RequestHeader("Idempotency-Key") UUID key,
                                       @RequestBody @Valid ReservationRequest request,
                                       @AuthenticationPrincipal Jwt jwt) {
        return reservations.reserve(key, request, Actor.from(jwt));
    }

    @GetMapping("/{id}")
    public ReservationResponse get(@PathVariable UUID id) {
        return reservations.get(id);
    }

    @PutMapping("/{id}/commit")
    public ReservationResponse commit(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return reservations.commit(id, Actor.from(jwt));
    }

    @PutMapping("/{id}/release")
    public ReservationResponse release(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return reservations.release(id, Actor.from(jwt));
    }
}
