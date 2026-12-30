package com.commercehub.inventory.controller;

import com.commercehub.inventory.dto.request.AdjustmentRequest;
import com.commercehub.inventory.dto.request.StockSetup;
import com.commercehub.inventory.dto.response.AvailabilityResponse;
import com.commercehub.inventory.dto.response.MovementResponse;
import com.commercehub.inventory.dto.response.StockResponse;
import com.commercehub.inventory.security.Actor;
import com.commercehub.inventory.service.StockService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/inventory")
public class StockController {
    private final StockService service;

    public StockController(StockService service) {
        this.service = service;
    }

    @PutMapping("/stock/{sku}")
    public StockResponse initialize(@PathVariable @Pattern(regexp = "[A-Z0-9][A-Z0-9._-]{0,63}") String sku,
                                    @Valid @RequestBody StockSetup request) {
        return service.initialize(sku, request.productId());
    }

    @GetMapping("/availability/{sku}")
    public AvailabilityResponse availability(@PathVariable String sku) {
        return service.availability(sku);
    }

    @PostMapping("/stock/{sku}/adjustments")
    public MovementResponse adjust(@PathVariable String sku, @RequestHeader("Idempotency-Key") UUID key,
                                   @Valid @RequestBody AdjustmentRequest request, @AuthenticationPrincipal Jwt jwt) {
        return service.adjust(sku, key, request, Actor.from(jwt));
    }

    @GetMapping("/stock/{sku}/movements")
    public List<MovementResponse> movements(@PathVariable String sku,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return service.history(sku, page, size);
    }
}
