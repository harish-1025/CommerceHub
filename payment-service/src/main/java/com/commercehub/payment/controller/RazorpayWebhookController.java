package com.commercehub.payment.controller;

import java.util.Set;
import java.util.UUID;
import com.commercehub.payment.repository.PaymentRepository;
import com.commercehub.payment.security.WebhookSignature;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

@RestController
public class RazorpayWebhookController {
    private final WebhookSignature verifier;
    private final PaymentRepository payments;
    private final JsonMapper json;

    public RazorpayWebhookController(WebhookSignature verifier, PaymentRepository payments, JsonMapper json) {
        this.verifier = verifier;
        this.payments = payments;
        this.json = json;
    }

    @PostMapping(value = "/webhooks/v1/razorpay", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void receive(@RequestHeader(value = "X-Razorpay-Signature", required = false) String signature,
                        @RequestHeader("X-Razorpay-Event-Id") String eventId, @RequestBody byte[] payload) {
        if (!verifier.valid(payload, signature)) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        if (eventId.isBlank() || eventId.length() > 255) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        try {
            var event = json.readTree(payload);
            String type = event.path("event").asString("");
            if (!Set.of("payment_link.paid", "payment_link.cancelled", "payment_link.expired").contains(type)) return;
            var link = event.at("/payload/payment_link/entity");
            String reference = link.path("reference_id").asString("");
            // One Razorpay account can also receive events for links created outside CommerceHub.
            UUID orderId;
            try {
                orderId = UUID.fromString(reference);
            } catch (IllegalArgumentException otherMerchantReference) {
                return;
            }
            String id = link.path("id").asString("");
            if (!id.startsWith("plink_")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            payments.notifyLink(eventId, orderId, id, type.equals("payment_link.paid"));
        } catch (JacksonException malformed) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid webhook JSON");
        }
    }
}
