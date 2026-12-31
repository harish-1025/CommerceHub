package com.commercehub.payment.gateway;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import com.commercehub.payment.entity.*;
import com.commercehub.payment.exception.PaymentUnavailable;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class RazorpayGateway implements PaymentGateway {
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Charge(String status, Long amount, @JsonProperty("payment_id") String id) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Link(String id, @JsonProperty("reference_id") String reference, Long amount, String currency, String status,
                @JsonProperty("amount_paid") Long paid, @JsonProperty("short_url") String url, List<Charge> payments) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Links(@JsonProperty("payment_links") List<Link> links) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Refund(String id, @JsonProperty("payment_id") String charge, Long amount, String currency, String status) {}

    private final RestClient http;
    public RazorpayGateway(@Qualifier("razorpayHttp") RestClient http) { this.http = http; }

    @Override
    public Payment reconcileLink(Payment payment) {
        try {
            Link link = payment.linkId() == null ? findOrCreate(payment) : fetch(payment.linkId());
            if (link == null) return payment.transition(PaymentState.UNPAID); // No link and the hold has expired.
            validate(payment, link);
            if ("created".equals(link.status()) && !payment.holdUntil().isAfter(Instant.now())) {
                link = http.post().uri("/payment_links/{id}/cancel", link.id()).retrieve().body(Link.class);
                validate(payment, link);
            }
            return switch (link.status()) {
                case "created" -> {
                    if (link.url() == null || !link.url().startsWith("https://") || URI.create(link.url()).getHost() == null) {
                        throw invalid();
                    }
                    yield payment.link(PaymentState.OPEN, link.id(), link.url(), null);
                }
                case "paid" -> paid(payment, link);
                case "expired", "cancelled" -> {
                    if (link.paid() == null || link.paid() != 0L) throw invalid();
                    yield payment.link(PaymentState.UNPAID, link.id(), null, null);
                }
                default -> throw invalid();
            };
        } catch (RestClientException | IllegalArgumentException error) {
            throw new PaymentUnavailable("Razorpay link outcome is unknown", error);
        }
    }

    private Link findOrCreate(Payment p) {
        var result = http.get().uri("/payment_links?reference_id={ref}", p.orderId()).retrieve().body(Links.class);
        if (result == null || result.links() == null || result.links().size() > 1) throw invalid();
        if (!result.links().isEmpty()) {
            var match = result.links().getFirst();
            validate(p, match);
            return fetch(match.id());
        }
        if (!p.holdUntil().isAfter(Instant.now())) return null;
        // Razorpay requires a link expiry at least 15 minutes in the future. The inventory deadline remains authoritative.
        long expiry = Math.max(p.holdUntil().getEpochSecond(), Instant.now().plusSeconds(16 * 60).getEpochSecond());
        var request = Map.of("amount", p.amount(), "currency", p.currency(), "reference_id", p.orderId().toString(),
                "description", "CommerceHub order " + p.orderId(), "accept_partial", false, "expire_by", expiry,
                "notify", Map.of("sms", false, "email", false), "reminder_enable", false);
        var created = http.post().uri("/payment_links").body(request).retrieve().body(Link.class);
        validate(p, created);
        return created;
    }

    private Link fetch(String id) {
        var link = http.get().uri("/payment_links/{id}", id).retrieve().body(Link.class);
        if (link == null || !id.equals(link.id())) throw invalid();
        return link;
    }

    private void validate(Payment p, Link link) {
        if (link == null || link.id() == null || !link.id().startsWith("plink_")
                || (p.linkId() != null && !p.linkId().equals(link.id()))
                || !p.orderId().toString().equals(link.reference()) || link.amount() == null || p.amount() != link.amount()
                || !p.currency().equals(link.currency()) || link.status() == null) throw invalid();
    }

    private Payment paid(Payment p, Link link) {
        if (link.paid() == null || link.paid() != p.amount() || link.payments() == null) throw invalid();
        var captures = link.payments().stream().filter(c -> c != null && "captured".equals(c.status())).toList();
        if (captures.size() != 1) throw invalid();
        var charge = captures.getFirst();
        if (charge.amount() == null || charge.amount() != p.amount() || charge.id() == null || !charge.id().startsWith("pay_")) {
            throw invalid();
        }
        return p.link(PaymentState.CAPTURED, link.id(), null, charge.id());
    }

    @Override
    public Payment reconcileRefund(Payment p) {
        try {
            var refund = p.refundId() == null
                    ? http.post().uri("/payments/{id}/refund", p.chargeId()).header("X-Refund-Idempotency", p.orderId().toString())
                        .body(Map.of("amount", p.amount(), "receipt", p.orderId().toString(), "speed", "normal"))
                        .retrieve().body(Refund.class)
                    : http.get().uri("/payments/{pid}/refunds/{rid}", p.chargeId(), p.refundId()).retrieve().body(Refund.class);
            if (refund == null || refund.id() == null || !refund.id().startsWith("rfnd_") || !p.chargeId().equals(refund.charge())
                    || (p.refundId() != null && !p.refundId().equals(refund.id())) || refund.amount() == null
                    || refund.amount() != p.amount() || !p.currency().equals(refund.currency()) || refund.status() == null) throw invalid();
            var next = switch (refund.status()) {
                case "pending" -> PaymentState.REFUND_PENDING;
                case "processed" -> PaymentState.REFUND_PROCESSED;
                case "failed" -> PaymentState.REFUND_FAILED;
                default -> throw invalid();
            };
            return p.refund(next, refund.id());
        } catch (RestClientException error) {
            throw new PaymentUnavailable("Razorpay refund outcome is unknown", error);
        }
    }

    private PaymentUnavailable invalid() { return new PaymentUnavailable("Razorpay response requires reconciliation"); }
}
