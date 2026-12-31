package com.commercehub.auth.controller;

import java.util.UUID;
import com.commercehub.auth.repository.AccountRepository;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/internal/v1/notification-recipients")
public class NotificationRecipientController {
    public record Recipient(String email) {}

    private final AccountRepository accounts;

    public NotificationRecipientController(AccountRepository accounts) { this.accounts = accounts; }

    @GetMapping("/{accountId}")
    public ResponseEntity<Recipient> get(@PathVariable UUID accountId) {
        return accounts.notificationEmail(accountId)
                .map(email -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Recipient(email)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
