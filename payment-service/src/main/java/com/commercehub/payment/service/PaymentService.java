package com.commercehub.payment.service;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import com.commercehub.payment.client.OrderClient;
import com.commercehub.payment.dto.PaymentView;
import com.commercehub.payment.entity.*;
import com.commercehub.payment.exception.PaymentUnavailable;
import com.commercehub.payment.gateway.PaymentGateway;
import com.commercehub.payment.repository.PaymentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PaymentService {
    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    private final PaymentRepository payments;
    private final OrderClient orders;
    private final PaymentGateway gateway;

    public PaymentService(PaymentRepository payments, OrderClient orders, PaymentGateway gateway) {
        this.payments = payments;
        this.orders = orders;
        this.gateway = gateway;
    }

    public PaymentView start(UUID id, String issuer, String subject) {
        if (payments.owned(id, issuer, subject).isEmpty()) {
            var quote = orders.quote(id, subject);
            if (!"AWAITING_PAYMENT".equals(quote.status()) || quote.expiresAt() == null || !quote.expiresAt().isAfter(Instant.now())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Order has no active payment window");
            }
            long minor;
            try {
                minor = quote.total().movePointRight(2).longValueExact();
            } catch (ArithmeticException invalid) {
                throw unsupported();
            }
            if (!Set.of("INR", "USD").contains(quote.currency()) || minor <= 0) throw unsupported();
            payments.insert(new Payment(id, issuer, subject, minor, quote.currency(), quote.expiresAt(), PaymentState.CREATING,
                    null, null, null, null));
        }
        owned(id, issuer, subject);
        advance(id);
        return read(id, issuer, subject);
    }

    public PaymentView read(UUID id, String issuer, String subject) {
        return PaymentView.from(owned(id, issuer, subject));
    }

    private Payment owned(UUID id, String issuer, String subject) {
        return payments.owned(id, issuer, subject).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    public void advance(UUID id) {
        UUID lease = UUID.randomUUID();
        if (!payments.claim(id, lease)) return;
        var p = payments.get(id);
        try {
            Payment next = switch (p.state()) {
                case CREATING, OPEN -> gateway.reconcileLink(p);
                case CAPTURED -> switch (orders.settle(p, "CAPTURED")) {
                    case "CONFIRMED" -> p.transition(PaymentState.CONFIRMED);
                    case "REFUND_PENDING" -> p.transition(PaymentState.REFUND_REQUIRED);
                    default -> throw new PaymentUnavailable("Order capture is unresolved");
                };
                case UNPAID -> acknowledged(p, "UNPAID", "PAYMENT_CANCELLED", PaymentState.CLOSED);
                case REFUND_REQUIRED, REFUND_PENDING -> gateway.reconcileRefund(p);
                case REFUND_PROCESSED -> acknowledged(p, "REFUNDED", "REFUNDED", PaymentState.REFUNDED);
                default -> p;
            };
            Instant nextRun = switch (next.state()) {
                case CONFIRMED, CLOSED, REFUNDED, REFUND_FAILED -> null;
                case OPEN, REFUND_PENDING -> Instant.now().plusSeconds(15);
                default -> Instant.now();
            };
            payments.save(next, lease, nextRun);
        } catch (PaymentUnavailable unknown) {
            payments.save(p, lease, Instant.now().plusSeconds(5));
            log.warn("Payment {} awaiting reconciliation: {}", id, unknown.getMessage());
        }
    }

    private Payment acknowledged(Payment p, String signal, String expected, PaymentState next) {
        if (!expected.equals(orders.settle(p, signal))) throw new PaymentUnavailable("Order settlement is unresolved");
        return p.transition(next);
    }

    private ResponseStatusException unsupported() {
        return new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "A positive INR or USD total in exact minor units is required");
    }
}
