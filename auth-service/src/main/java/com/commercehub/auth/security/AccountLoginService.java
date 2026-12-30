package com.commercehub.auth.security;

import java.util.Locale;

import com.commercehub.auth.entity.Account;
import com.commercehub.auth.repository.AccountRepository;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
public class AccountLoginService implements UserDetailsService {

    private final AccountRepository accounts;

    public AccountLoginService(AccountRepository accounts) {
        this.accounts = accounts;
    }

    @Override
    public UserDetails loadUserByUsername(String email) {
        Account account = accounts.findByEmail(email.strip().toLowerCase(Locale.ROOT))
                .orElseThrow(() -> new UsernameNotFoundException("Invalid credentials"));
        // Spring uses this name as the token subject. Email is only the login identifier.
        return User.withUsername(account.id().toString())
                .password(account.passwordHash())
                .roles(account.role().name())
                .build();
    }
}
