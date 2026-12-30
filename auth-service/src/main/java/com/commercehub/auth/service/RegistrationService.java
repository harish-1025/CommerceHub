package com.commercehub.auth.service;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import com.commercehub.auth.dto.request.RegistrationRequest;
import com.commercehub.auth.dto.response.AccountResponse;
import com.commercehub.auth.entity.Account;
import com.commercehub.auth.entity.AccountRole;
import com.commercehub.auth.exception.DuplicateEmailException;
import com.commercehub.auth.exception.InvalidPasswordException;
import com.commercehub.auth.repository.AccountRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class RegistrationService {

    private final AccountRepository accounts;
    private final PasswordEncoder passwords;

    public RegistrationService(AccountRepository accounts, PasswordEncoder passwords) {
        this.accounts = accounts;
        this.passwords = passwords;
    }

    public AccountResponse register(RegistrationRequest request) {
        if (request.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new InvalidPasswordException();
        }

        Account customer = new Account(UUID.randomUUID(), request.email(),
                passwords.encode(request.password()), AccountRole.CUSTOMER);
        if (!accounts.insert(customer)) {
            throw new DuplicateEmailException();
        }
        return new AccountResponse(customer.id(), customer.email());
    }
}
