package com.commercehub.auth.controller;

import com.commercehub.auth.dto.request.RegistrationRequest;
import com.commercehub.auth.dto.response.AccountResponse;
import com.commercehub.auth.service.RegistrationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AccountController {

    private final RegistrationService registration;

    public AccountController(RegistrationService registration) {
        this.registration = registration;
    }

    @PostMapping(path = "/api/v1/auth/accounts", consumes = "application/json")
    @ResponseStatus(HttpStatus.CREATED)
    public AccountResponse register(@Valid @RequestBody RegistrationRequest request) {
        return registration.register(request);
    }
}
