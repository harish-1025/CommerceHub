package com.commercehub.payment.client;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import com.commercehub.payment.entity.Payment;
import com.commercehub.payment.exception.PaymentUnavailable;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;

@Component
public class OrderClient {
    public record Quote(UUID id, BigDecimal total, String currency, Instant expiresAt, String status) {}
    record Outcome(String status) {}
    private final RestClient http;
    private final ServiceCredentials tokens;

    public OrderClient(@Qualifier("orderHttp") RestClient http, ServiceCredentials tokens) {
        this.http = http;
        this.tokens = tokens;
    }

    public Quote quote(UUID id, String subject) {
        try {
            var quote = http.get().uri("/internal/v1/payment-orders/{id}?accountId={subject}", id, subject)
                    .headers(h -> h.setBearerAuth(tokens.token("order-settlement"))).retrieve().body(Quote.class);
            if (quote == null || !id.equals(quote.id()) || quote.total() == null || quote.currency() == null || quote.status() == null) {
                throw new PaymentUnavailable("Order returned an incomplete quote");
            }
            return quote;
        } catch (HttpClientErrorException.NotFound missing) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        } catch (RestClientException | IllegalStateException error) {
            throw new PaymentUnavailable("Order Service is unavailable", error);
        }
    }

    public String settle(Payment p, String signal) {
        try {
            var outcome = http.put().uri("/internal/v1/payment-orders/{id}?accountId={subject}", p.orderId(), p.subject())
                    .headers(h -> h.setBearerAuth(tokens.token("order-settlement")))
                    .body(Map.of("amount", BigDecimal.valueOf(p.amount(), 2), "currency", p.currency(), "signal", signal))
                    .retrieve().body(Outcome.class);
            if (outcome == null || outcome.status() == null) throw new PaymentUnavailable("Order settlement is unconfirmed");
            return outcome.status();
        } catch (RestClientException | IllegalStateException error) {
            throw new PaymentUnavailable("Order settlement is unconfirmed", error);
        }
    }
}
