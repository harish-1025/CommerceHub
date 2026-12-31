package com.commercehub.order;

import java.math.BigDecimal;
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
import com.commercehub.order.exception.DependencyException;
import com.commercehub.order.service.ReservationRecovery;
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
import org.springframework.test.web.servlet.ResultActions;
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
@SpringBootTest(properties = {"OIDC_ISSUER_URI=https://issuer.example", "ORDER_CART_CLIENT_SECRET=cart-test-secret",
        "AUTH_ORDER_CLIENT_SECRET=inventory-test-secret", "order.recovery-delay=1h",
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
