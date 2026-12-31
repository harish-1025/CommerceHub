package com.commercehub.order;

import java.math.BigDecimal;
import java.net.SocketTimeoutException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import com.commercehub.order.client.*;
import com.commercehub.order.entity.Order;
import com.commercehub.order.entity.OrderItem;
import com.commercehub.order.entity.OrderStatus;
import com.commercehub.order.entity.Shopper;
import com.commercehub.order.repository.OrderRepository;
import com.commercehub.order.service.ReservationCoordinator;
import com.commercehub.order.exception.DependencyException;
import com.commercehub.order.service.ReservationRecovery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.RestClient;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers
@SpringBootTest(properties = {"OIDC_ISSUER_URI=https://issuer.example", "ORDER_CART_CLIENT_SECRET=cart-test-secret",
        "AUTH_ORDER_CLIENT_SECRET=inventory-test-secret", "order.recovery-delay=1h", "order.outbox-enabled=false",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=https://issuer.example/keys"})
@AutoConfigureMockMvc
class CheckoutContractTests {
    private static final String ORDERS = "/api/v1/orders";
    private static final BigDecimal PRICE = new BigDecimal("9.1234");
    private static final String CONFIRMATION = """
            {"currency":"USD","items":[{"productId":7,"quantity":2,"unitPrice":9.1234}]}
            """;
    @Container static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");
    @Autowired MockMvc api;
    @Autowired JdbcClient db;
    @Autowired OrderRepository orders;
    @Autowired org.springframework.transaction.support.TransactionTemplate transactions;
    @Autowired ReservationRecovery recovery;
    @MockitoBean CartClient cart;
    @MockitoBean CatalogClient catalog;
    @MockitoBean ReservationClient inventory;
    private final String owner = UUID.randomUUID().toString();

    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry settings) {
        settings.add("spring.datasource.url", postgres::getJdbcUrl);
        settings.add("spring.datasource.username", postgres::getUsername);
        settings.add("spring.datasource.password", postgres::getPassword);
    }

    @BeforeEach
    void availableCart() {
        when(cart.snapshot(owner)).thenReturn(new CartClient.Snapshot(List.of(new CartClient.Line(7, "BOOK", 2, PRICE)), "USD"));
        when(catalog.publishedProduct(7)).thenReturn(product(PRICE));
        when(inventory.lookup(any())).thenReturn(Optional.empty());
        when(inventory.reserve(any())).thenAnswer(call -> receipt(call.getArgument(0)));
    }

    @Test
    void outcomeAndOutboxCommitTogetherAndRepeatedSettlementEmitsOneEvent() {
        var item = new OrderItem(7L, "BOOK", "Book", 1, PRICE);
        UUID id = UUID.randomUUID();
        orders.create(new Shopper("issuer", owner), UUID.randomUUID(), id, "USD", List.of(item));
        transactions.executeWithoutResult(tx -> {
            orders.storePaymentOutcome(id, OrderStatus.CONFIRMED);
            tx.setRollbackOnly();
        });
        assertThat(orders.get(id).status()).isEqualTo(OrderStatus.PENDING_RESERVATION);
        assertThat(events(id)).isEmpty();

        orders.storePaymentOutcome(id, OrderStatus.PAYMENT_CANCELLED);
        orders.storePaymentOutcome(id, OrderStatus.REFUND_PENDING);
        assertThat(events(id)).isEmpty();
        orders.storePaymentOutcome(id, OrderStatus.REFUNDED);
        orders.storePaymentOutcome(id, OrderStatus.REFUNDED);
        orders.storePaymentOutcome(id, OrderStatus.CONFIRMED);
        assertThat(events(id)).containsExactly("OrderRefunded");
    }

    private List<String> events(UUID orderId) {
        return db.sql("SELECT event_type FROM order_outbox WHERE order_id=?").param(orderId).query(String.class).list();
    }

    @ParameterizedTest
    @ValueSource(strings = {"INR", "USD"})
    void supportedCurrencyPreservesTheConfirmedTotalAndReservesStock(String currency) throws Exception {
        BigDecimal price = new BigDecimal("12.50");
        when(cart.snapshot(owner)).thenReturn(new CartClient.Snapshot(List.of(new CartClient.Line(7, "BOOK", 2, price)), currency));
        when(catalog.publishedProduct(7)).thenReturn(new CatalogClient.Product(7L, "BOOK", "Field Guide", price, currency, "PUBLISHED"));
        String confirmation = CONFIRMATION.replace("USD", currency).replace("9.1234", "12.50");
        checkout(UUID.randomUUID(), confirmation).andExpect(status().isCreated())
                .andExpect(jsonPath("$.currency").value(currency)).andExpect(jsonPath("$.subtotal").value(25))
                .andExpect(jsonPath("$.status").value("AWAITING_PAYMENT"));
        verify(inventory).reserve(any());
    }

    @Test
    void replayUsesTheSavedSnapshotEvenIfTheCartAndCatalogAreUnavailable() throws Exception {
        var key = UUID.randomUUID();
        checkout(key, CONFIRMATION).andExpect(status().isCreated())
                .andExpect(jsonPath("$.subtotal").value(18.2468))
                .andExpect(jsonPath("$.status").value("AWAITING_PAYMENT"));
        when(cart.snapshot(owner)).thenThrow(new DependencyException("Cart Service"));
        when(catalog.publishedProduct(7)).thenThrow(new DependencyException("Product Service"));
        checkout(key, CONFIRMATION).andExpect(status().isOk());
        checkout(key, CONFIRMATION.replace("9.1234", "7.50")).andExpect(status().isConflict());
        verify(inventory, times(1)).reserve(any());
    }

    @Test
    void twoConcurrentClicksCreateOneOrderAndOneHold() throws Exception {
        var key = UUID.randomUUID();
        var bothReady = new CountDownLatch(2);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var calls = java.util.stream.IntStream.range(0, 2).mapToObj(i -> workers.submit(() -> {
                bothReady.countDown();
                assertThat(bothReady.await(10, TimeUnit.SECONDS)).isTrue();
                return checkout(key, CONFIRMATION).andReturn().getResponse().getStatus();
            })).toList();
            for (var call : calls) {
                assertThat(call.get(20, TimeUnit.SECONDS)).isIn(200, 201, 202);
            }
        }
        assertThat(db.sql("SELECT count(*) FROM orders WHERE subject = ?").param(owner).query(Long.class).single()).isEqualTo(1);
        verify(inventory, times(1)).reserve(any());
        checkout(key, CONFIRMATION).andExpect(jsonPath("$.status").value("AWAITING_PAYMENT"));
    }

    @Test
    void workerRecoversTheExistingHoldAfterInventoryAcceptsButItsReplyIsLost() throws Exception {
        var held = new AtomicReference<ReservationClient.Receipt>();
        when(inventory.lookup(any())).thenAnswer(call -> Optional.ofNullable(held.get()));
        doAnswer(call -> {
            held.set(receipt(call.getArgument(0)));
            throw new DependencyException("Inventory Service", new java.net.SocketTimeoutException("read timed out"));
        }).when(inventory).reserve(any());
        var key = UUID.randomUUID();
        checkout(key, CONFIRMATION).andExpect(status().isAccepted()).andExpect(jsonPath("$.status").value("PENDING_RESERVATION"));
        db.sql("UPDATE orders SET next_attempt_at = now() WHERE id = ?").param(held.get().id()).update();
        recovery.recover();
        checkout(key, CONFIRMATION).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(held.get().id().toString())).andExpect(jsonPath("$.status").value("AWAITING_PAYMENT"));
        verify(inventory, times(1)).reserve(any());
        db.sql("UPDATE orders SET reservation_expires_at = now() - interval '1 second' WHERE id = ?").param(held.get().id()).update();
        recovery.recover();
        checkout(key, CONFIRMATION).andExpect(status().isConflict()).andExpect(jsonPath("$.status").value("EXPIRED"));
    }

    @Test
    void changedPricesRequireFreshConfirmationAndFailuresBeforeSnapshotCreateNoOrder() throws Exception {
        var key = UUID.randomUUID();
        when(catalog.publishedProduct(7)).thenReturn(product(new BigDecimal("10.00")));
        checkout(key, CONFIRMATION).andExpect(status().isConflict());
        when(cart.snapshot(owner)).thenThrow(new DependencyException("Cart Service"));
        checkout(key, CONFIRMATION).andExpect(status().isServiceUnavailable());
        assertThat(db.sql("SELECT count(*) FROM orders WHERE subject = ?").param(owner).query(Long.class).single()).isZero();
        verifyNoInteractions(inventory);
    }

    @Test
    void rejectedStockIsTerminalAndInputsAreValidatedBeforeCheckout() throws Exception {
        var key = UUID.randomUUID();
        checkout(key, CONFIRMATION.replace("\"quantity\":2", "\"quantity\":0")).andExpect(status().isBadRequest());
        doThrow(new ReservationClient.StockUnavailable()).when(inventory).reserve(any());
        checkout(key, CONFIRMATION).andExpect(status().isConflict()).andExpect(jsonPath("$.status").value("STOCK_REJECTED"));
        checkout(key, CONFIRMATION).andExpect(status().isConflict());
        verify(inventory, times(1)).reserve(any());
    }

    @Test
    void aLostReserveReplyAndAnIncompleteReceiptKeepTheOrderPendingUntilBothLinesAreConfirmed() throws Exception {
        UUID id = UUID.randomUUID();
        UUID key = UUID.randomUUID();
        var lines = List.of(new OrderItem(7, "BOOK", "Field Guide", 2, PRICE),
                new OrderItem(8, "MAP", "Map", 3, new BigDecimal("1.2500")));
        orders.create(new Shopper("https://issuer.example", owner), key, id, "USD", lines);

        var http = RestClient.builder().baseUrl("http://inventory.test");
        var transport = MockRestServiceServer.bindTo(http).build();
        var credentials = mock(ServiceCredentials.class);
        when(credentials.token("inventory-writer")).thenReturn("test-inventory-token");
        var coordinator = new ReservationCoordinator(orders, new ReservationClient(http.build(), credentials));
        String collection = "http://inventory.test/internal/v1/reservations";
        String lookup = collection + "/" + id;
        String expiry = Instant.now().plusSeconds(600).toString();
        String receipt = """
                {"id":"%s","orderReference":"%s","status":"ACTIVE","expiresAt":"%s","items":%s}
                """;
        transport.expect(requestTo(lookup)).andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
        transport.expect(requestTo(collection)).andExpect(method(HttpMethod.POST))
                .andExpect(header("Idempotency-Key", id.toString()))
                .andExpect(header("Authorization", "Bearer test-inventory-token"))
                .andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers.content().json("""
                        {"orderReference":"%s","items":[{"sku":"BOOK","quantity":2},{"sku":"MAP","quantity":3}]}
                        """.formatted(id)))
                .andRespond(withException(new SocketTimeoutException("Lost reserve response")));
        transport.expect(requestTo(lookup)).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(receipt.formatted(id, id, expiry, "{\"BOOK\":2}"), MediaType.APPLICATION_JSON));
        transport.expect(requestTo(lookup)).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(receipt.formatted(id, id, expiry, "{\"BOOK\":2,\"MAP\":3}"), MediaType.APPLICATION_JSON));

        assertThat(coordinator.advance(id).status()).isEqualTo(OrderStatus.PENDING_RESERVATION);
        // Model recovery after the checkout window. An existing hold must still be reconciled.
        db.sql("UPDATE orders SET created_at = now() - interval '11 minutes', next_attempt_at = now() WHERE id = ?")
                .param(id).update();
        assertThat(coordinator.advance(id).status()).isEqualTo(OrderStatus.PENDING_RESERVATION);
        db.sql("UPDATE orders SET next_attempt_at = now() WHERE id = ?").param(id).update();
        assertThat(coordinator.advance(id).status()).isEqualTo(OrderStatus.AWAITING_PAYMENT);
        transport.verify();

        String reordered = """
                {"currency":"USD","items":[{"productId":8,"quantity":3,"unitPrice":1.25},
                                          {"productId":7,"quantity":2,"unitPrice":9.1234}]}
                """;
        checkout(key, reordered).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.items.length()").value(2)).andExpect(jsonPath("$.subtotal").value(21.9968));
        verifyNoInteractions(cart, catalog, inventory);
    }

    @Test
    void overdueCheckoutExpiresOnlyAfterInventoryConfirmsThatNoHoldExists() throws Exception {
        var key = UUID.randomUUID();
        doThrow(new DependencyException("Inventory Service")).doReturn(Optional.empty()).when(inventory).lookup(any());
        checkout(key, CONFIRMATION).andExpect(status().isAccepted());
        db.sql("""
                UPDATE orders SET created_at = now() - interval '11 minutes', next_attempt_at = now()
                WHERE subject = ? AND checkout_key = ?
                """).params(owner, key).update();
        recovery.recover();
        checkout(key, CONFIRMATION).andExpect(status().isConflict()).andExpect(jsonPath("$.status").value("EXPIRED"));
        verify(inventory, times(2)).lookup(any());
        verify(inventory, never()).reserve(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"currency\":\"USD\",\"items\":[]}",
            "{\"currency\":\"USD\",\"items\":[null]}",
            "{\"currency\":\"USD\",\"items\":[{\"productId\":7,\"quantity\":1.5,\"unitPrice\":9.1234}]}",
            "{\"currency\":\"USD\",\"items\":[{\"productId\":7,\"quantity\":2,\"unitPrice\":9.12345}]}"})
    void invalidConfirmationsAreRejectedBeforeAnyDependencyCall(String payload) throws Exception {
        checkout(UUID.randomUUID(), payload).andExpect(status().isBadRequest());
        verifyNoInteractions(cart, catalog, inventory);
    }

    @Test
    void paymentLookupAndSettlementRequireTheMachineIdentityAndTheOrderOwner() throws Exception {
        UUID key = UUID.randomUUID();
        checkout(key, CONFIRMATION).andExpect(status().isCreated());
        var shopper = new Shopper("https://issuer.example", owner);
        var order = orders.byKey(shopper, key).orElseThrow();
        String path = "/internal/v1/payment-orders/" + order.id();
        var scope = new SimpleGrantedAuthority("SCOPE_orders.settle");
        var machine = jwt().jwt(token -> token.issuer(shopper.issuer()).subject("commercehub-payment-order")).authorities(scope);
        var customer = jwt().jwt(token -> token.issuer(shopper.issuer()).subject(owner)).authorities(scope);
        String body = """
                {"signal":"CAPTURED","amount":18.2468,"currency":"USD"}
                """;
        api.perform(get(path).param("accountId", owner)).andExpect(status().isUnauthorized());
        api.perform(get(path).param("accountId", owner).with(customer)).andExpect(status().isForbidden());
        api.perform(put(path).param("accountId", owner).with(customer).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());

        String other = UUID.randomUUID().toString();
        api.perform(get(path).param("accountId", other).with(machine)).andExpect(status().isNotFound());
        api.perform(put(path).param("accountId", other).with(machine).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());
        api.perform(get(path).param("accountId", owner).with(machine)).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(order.id().toString())).andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.status").value("AWAITING_PAYMENT"));
        api.perform(put(path).param("accountId", owner).with(machine).contentType(MediaType.APPLICATION_JSON)
                        .content(body.replace("18.2468", "10"))).andExpect(status().isConflict());
        assertThat(orders.get(order.id()).status()).isEqualTo(OrderStatus.AWAITING_PAYMENT);
        verify(inventory, never()).settle(any(), anyBoolean());
        assertThat(events(order.id())).isEmpty();
    }

    private ResultActions checkout(UUID key, String body) throws Exception {
        return api.perform(post(ORDERS + "/checkout").header("Idempotency-Key", key)
                .with(jwt().jwt(token -> token.issuer("https://issuer.example").subject(owner))
                        .authorities(new SimpleGrantedAuthority("SCOPE_orders.self")))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private CatalogClient.Product product(BigDecimal price) {
        return new CatalogClient.Product(7L, "BOOK", "Field Guide", price, "USD", "PUBLISHED");
    }

    private ReservationClient.Receipt receipt(Order order) {
        return new ReservationClient.Receipt(order.id(), order.id().toString(), "ACTIVE", Instant.now().plusSeconds(600),
                Map.of("BOOK", 2));
    }
}
