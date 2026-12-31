package com.commercehub.payment;

import java.net.SocketTimeoutException;
import java.time.Instant;
import java.util.UUID;
import com.commercehub.payment.entity.*;
import com.commercehub.payment.exception.PaymentUnavailable;
import com.commercehub.payment.gateway.RazorpayGateway;
import org.junit.jupiter.api.Test;
import org.springframework.http.*;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class RazorpayGatewayTests {
    private final RestClient.Builder http = RestClient.builder().baseUrl("https://provider.test/v1");
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(http).build();
    private final RazorpayGateway gateway = new RazorpayGateway(http.build());
    private final UUID order = UUID.randomUUID();
    private final Payment payment = new Payment(order, "issuer", "shopper", 4250, "INR", Instant.now().plusSeconds(200),
            PaymentState.CAPTURED, "plink_1", null, "pay_1", null);

    @Test
    void lostRefundResponseReusesTheKeyAndPollsTheSameRefundToCompletion() {
        String create = "https://provider.test/v1/payments/pay_1/refund";
        String refund = """
                {"id":"rfnd_1","payment_id":"pay_1","amount":4250,"currency":"INR","status":"%s"}
                """;
        server.expect(requestTo(create)).andExpect(method(HttpMethod.POST))
                .andExpect(header("X-Refund-Idempotency", order.toString())).andRespond(withException(new SocketTimeoutException()));
        server.expect(requestTo(create)).andExpect(header("X-Refund-Idempotency", order.toString()))
                .andExpect(content().json("{\"amount\":4250,\"receipt\":\"" + order + "\",\"speed\":\"normal\"}"))
                .andRespond(withSuccess(refund.formatted("pending"), MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://provider.test/v1/payments/pay_1/refunds/rfnd_1")).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(refund.formatted("processed"), MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> gateway.reconcileRefund(payment)).isInstanceOf(PaymentUnavailable.class);
        var pending = gateway.reconcileRefund(payment);
        assertThat(pending.state()).isEqualTo(PaymentState.REFUND_PENDING);
        assertThat(gateway.reconcileRefund(pending).state()).isEqualTo(PaymentState.REFUND_PROCESSED);
        server.verify();
    }

    @Test
    void expiredHoldCancelsTheOpenLinkBeforeUnpaidSettlement() {
        var expired = new Payment(order, "issuer", "shopper", 4250, "INR", Instant.now().minusSeconds(1),
                PaymentState.OPEN, "plink_1", "https://example.test/pay", null, null);
        String link = """
                {"id":"plink_1","reference_id":"%s","amount":4250,"amount_paid":0,"currency":"INR","status":"%s"}
                """;
        String url = "https://provider.test/v1/payment_links/plink_1";
        server.expect(requestTo(url)).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(link.formatted(order, "created"), MediaType.APPLICATION_JSON));
        server.expect(requestTo(url + "/cancel")).andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(link.formatted(order, "cancelled"), MediaType.APPLICATION_JSON));

        var closed = gateway.reconcileLink(expired);
        assertThat(closed.state()).isEqualTo(PaymentState.UNPAID);
        assertThat(closed.checkoutUrl()).isNull();
        server.verify();
    }

    @Test
    void failedRefundRetainsItsReferenceForInvestigation() {
        var pending = payment.refund(PaymentState.REFUND_PENDING, "rfnd_1");
        server.expect(requestTo("https://provider.test/v1/payments/pay_1/refunds/rfnd_1"))
                .andExpect(method(HttpMethod.GET)).andRespond(withSuccess("""
                        {"id":"rfnd_1","payment_id":"pay_1","amount":4250,"currency":"INR","status":"failed"}
                        """, MediaType.APPLICATION_JSON));

        var failed = gateway.reconcileRefund(pending);
        assertThat(failed.state()).isEqualTo(PaymentState.REFUND_FAILED);
        assertThat(failed.refundId()).isEqualTo("rfnd_1");
        server.verify();
    }

    @Test
    void aPaidLinkWithTheWrongCaptureAmountCannotConfirmAnOrder() {
        server.expect(requestTo("https://provider.test/v1/payment_links/plink_1")).andRespond(withSuccess("""
                {"id":"plink_1","reference_id":"%s","amount":4250,"amount_paid":4250,"currency":"INR","status":"paid",
                 "payments":[{"status":"captured","amount":4200,"payment_id":"pay_1"}]}
                """.formatted(order), MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> gateway.reconcileLink(payment)).isInstanceOf(PaymentUnavailable.class);
        server.verify();
    }
}
