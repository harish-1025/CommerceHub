package com.commercehub.user.controller;

import com.commercehub.user.dto.request.SellerProfileRequest;
import com.commercehub.user.dto.response.SellerProfileResponse;
import com.commercehub.user.security.ProfileIdentity;
import com.commercehub.user.service.SellerProfileService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;

@RestController
@RequestMapping("/api/v1/users/me/seller-profile")
public class SellerProfileController {
    private final SellerProfileService service;

    public SellerProfileController(SellerProfileService service) {
        this.service = service;
    }

    @GetMapping
    public SellerProfileResponse get(@AuthenticationPrincipal Jwt jwt) {
        return service.get(ProfileIdentity.from(jwt));
    }

    @PostMapping
    public ResponseEntity<SellerProfileResponse> create(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody SellerProfileRequest request) {
        SellerProfileResponse response = service.create(ProfileIdentity.from(jwt), request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().build().toUri();
        return ResponseEntity.created(location).body(response);
    }

    @PutMapping
    public SellerProfileResponse update(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody SellerProfileRequest request) {
        return service.update(ProfileIdentity.from(jwt), request);
    }

    @DeleteMapping
    public ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt jwt) {
        service.delete(ProfileIdentity.from(jwt));
        return ResponseEntity.noContent().build();
    }
}
