package com.commercehub.payment;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import com.commercehub.payment.client.OrderClient;
import com.commercehub.payment.entity.*;
import com.commercehub.payment.exception.PaymentUnavailable;
import com.commercehub.payment.gateway.PaymentGateway;
import com.commercehub.payment.repository.PaymentRepository;
import com.commercehub.payment.service.PaymentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers
@SpringBootTest(properties = {"OIDC_ISSUER_URI=https://issuer.example","PAYMENT_ORDER_CLIENT_SECRET=fixture-machine-secret",
        "RAZORPAY_TEST_KEY_ID=rzp_test_fixture","RAZORPAY_TEST_KEY_SECRET=fixture-secret","RAZORPAY_WEBHOOK_SECRET=hook-secret",
        "payment.recovery-delay=1h","spring.security.oauth2.resourceserver.jwt.jwk-set-uri=https://issuer.example/keys"})
@AutoConfigureMockMvc
class PaymentContractTests {
    @Container static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry settings) {
        settings.add("spring.datasource.url", postgres::getJdbcUrl);
        settings.add("spring.datasource.username", postgres::getUsername);
        settings.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired MockMvc api;
    @Autowired JdbcClient db;
    @Autowired PaymentService service;
    @Autowired PaymentRepository payments;
    @MockitoBean PaymentGateway gateway;
    @MockitoBean OrderClient orders;
    final UUID id = UUID.randomUUID();
    final String owner = UUID.randomUUID().toString();
    final String path = "/api/v1/payments/orders/" + id;
    final Instant end = Instant.now().plusSeconds(300);
    final String link = "plink_" + id;
    final String charge = "pay_" + id;

    @BeforeEach
    void quote() {
        when(orders.quote(id, owner)).thenReturn(new OrderClient.Quote(id, new BigDecimal("42.50"), "INR", end, "AWAITING_PAYMENT"));
        when(gateway.reconcileLink(any())).thenAnswer(call -> call.<Payment>getArgument(0)
                .link(PaymentState.OPEN, link, "https://example.test/pay", null));
    }

    @Test
    void accessPriceAndRetriesUseOneOwnedPayment() throws Exception {
        api.perform(post(path)).andExpect(status().isUnauthorized());
        api.perform(post(path).with(jwt())).andExpect(status().isForbidden());
        api.perform(post(path).with(shopper(owner))).andExpect(status().isOk()).andExpect(jsonPath("$.amountMinor").value(4250));
        api.perform(post(path).with(shopper(owner))).andExpect(jsonPath("$.checkoutUrl").value("https://example.test/pay"));
        api.perform(get(path).with(shopper(UUID.randomUUID().toString()))).andExpect(status().isNotFound());
        verify(orders).quote(id, owner);
        verify(gateway).reconcileLink(any());
    }

    @Test
    void rejectsExpiredAndUnrepresentableOrderTotals() throws Exception {
        when(orders.quote(id, owner)).thenReturn(new OrderClient.Quote(id, BigDecimal.ONE, "INR", end, "EXPIRED"));
        api.perform(post(path).with(shopper(owner))).andExpect(status().isConflict());
        when(orders.quote(id, owner)).thenReturn(new OrderClient.Quote(id, new BigDecimal("4.1234"), "INR", end, "AWAITING_PAYMENT"));
        api.perform(post(path).with(shopper(owner))).andExpect(status().isUnprocessableEntity());
        verifyNoInteractions(gateway);
    }

    @Test
    void scheduledReconciliationCanConfirmPaymentWithoutAWebhook() throws Exception {
        api.perform(post(path).with(shopper(owner))).andExpect(status().isOk());
        doAnswer(call -> call.<Payment>getArgument(0).link(PaymentState.CAPTURED, link, null, charge))
                .when(gateway).reconcileLink(any());
        when(orders.settle(any(), eq("CAPTURED"))).thenReturn("CONFIRMED");

        advance();
        advance();
        api.perform(get(path).with(shopper(owner))).andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("CONFIRMED")).andExpect(jsonPath("$.checkoutUrl").isEmpty());
        advance();
        verify(orders, times(1)).settle(any(), eq("CAPTURED"));
        verify(gateway, never()).reconcileRefund(any());
    }

    @Test
    void signedDuplicateNotificationsTriggerVerificationAndLateCaptureIsRefunded() throws Exception {
        api.perform(post(path).with(shopper(owner))).andExpect(status().isOk());
        String payload = "{\"event\":\"payment_link.paid\",\"payload\":{\"payment_link\":{\"entity\":{\"reference_id\":\""
                + id + "\",\"id\":\"" + link + "\"}}}}";
        var mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("hook-secret".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String signature = HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        api.perform(post("/webhooks/v1/razorpay").contentType(MediaType.APPLICATION_JSON).content(payload + " ")
                .header("X-Razorpay-Event-Id", id).header("X-Razorpay-Signature", signature)).andExpect(status().isUnauthorized());
        for (int i = 0; i < 2; i++) {
            api.perform(post("/webhooks/v1/razorpay").contentType(MediaType.APPLICATION_JSON).content(payload)
                    .header("X-Razorpay-Event-Id", id).header("X-Razorpay-Signature", signature)).andExpect(status().isNoContent());
        }
        assertThat(db.sql("SELECT count(*) FROM payment_events WHERE order_id=?").param(id).query(Long.class).single()).isOne();
        doAnswer(call -> call.<Payment>getArgument(0).link(PaymentState.CAPTURED, link, null, charge))
                .when(gateway).reconcileLink(any());
        when(orders.settle(any(), eq("CAPTURED"))).thenReturn("REFUND_PENDING");
        when(orders.settle(any(), eq("REFUNDED"))).thenReturn("REFUNDED");
        when(gateway.reconcileRefund(any())).thenAnswer(call -> {
            Payment p = call.getArgument(0);
            return p.refund(p.refundId() == null ? PaymentState.REFUND_PENDING : PaymentState.REFUND_PROCESSED, "rfnd_" + id);
        });
        for (int i = 0; i < 5; i++) advance();
        api.perform(get(path).with(shopper(owner))).andExpect(jsonPath("$.state").value("REFUNDED"))
                .andExpect(jsonPath("$.checkoutUrl").isEmpty());
        verify(orders).settle(any(), eq("CAPTURED"));
        verify(orders).settle(any(), eq("REFUNDED"));
    }

    @Test
    void outageKeepsTheAttemptRecoverableAndTerminalClosureReleasesTheOrder() throws Exception {
        doThrow(new PaymentUnavailable("link creation timed out"))
                .doAnswer(call -> call.<Payment>getArgument(0).link(PaymentState.UNPAID, link, null, null))
                .when(gateway).reconcileLink(any());
        api.perform(post(path).with(shopper(owner))).andExpect(status().isAccepted());
        when(orders.settle(any(), eq("UNPAID"))).thenReturn("PAYMENT_CANCELLED");
        advance();
        advance();
        api.perform(get(path).with(shopper(owner))).andExpect(jsonPath("$.state").value("CLOSED"));
        verify(orders).quote(id, owner);
    }

    @Test
    void expiredWorkerLeasePreservesLatePaidNoticeAndFencesOffTheOldWorker() throws Exception {
        api.perform(post(path).with(shopper(owner))).andExpect(status().isOk());
        doAnswer(call -> call.<Payment>getArgument(0).link(PaymentState.UNPAID, link, null, null))
                .when(gateway).reconcileLink(any());
        advance();
        Payment unpaid = payments.get(id);
        assertThat(unpaid.state()).isEqualTo(PaymentState.UNPAID);

        UUID oldLease = UUID.randomUUID();
        db.sql("UPDATE payments SET next_run=now() WHERE order_id=?").param(id).update();
        assertThat(payments.claim(id, oldLease)).isTrue();
        payments.notifyLink("late-" + id, id, link, true);
        assertThat(payments.claim(id, UUID.randomUUID())).isFalse();
        db.sql("UPDATE payments SET lease_until=now()-interval '1 second' WHERE order_id=?").param(id).update();

        doAnswer(call -> call.<Payment>getArgument(0).link(PaymentState.CAPTURED, link, null, charge))
                .when(gateway).reconcileLink(any());
        advance();
        assertThat(payments.get(id).state()).isEqualTo(PaymentState.CAPTURED);
        payments.save(unpaid.transition(PaymentState.CLOSED), oldLease, null);
        assertThat(payments.get(id).state()).isEqualTo(PaymentState.CAPTURED);
        verify(orders, never()).settle(any(), eq("UNPAID"));
    }

    private void advance() {
        db.sql("UPDATE payments SET next_run=now() WHERE order_id=? AND next_run IS NOT NULL").param(id).update();
        service.advance(id);
    }

    private RequestPostProcessor shopper(String subject) {
        return jwt().jwt(token -> token.issuer("https://issuer.example").subject(subject))
                .authorities(new SimpleGrantedAuthority("SCOPE_payments.self"));
    }
}
