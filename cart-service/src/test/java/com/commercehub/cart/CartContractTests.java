package com.commercehub.cart;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers
@SpringBootTest(properties = {"spring.security.oauth2.resourceserver.jwt.issuer-uri=https://issuer.example",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=https://issuer.example/keys"})
@AutoConfigureMockMvc
class CartContractTests {
    private static final String CART = "/api/v1/cart";
    private static final StorefrontStub services = new StorefrontStub();

    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");
    @Autowired MockMvc api;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry settings) {
        settings.add("spring.datasource.url", postgres::getJdbcUrl);
        settings.add("spring.datasource.username", postgres::getUsername);
        settings.add("spring.datasource.password", postgres::getPassword);
        settings.add("cart.clients.product-url", services::url);
        settings.add("cart.clients.inventory-url", services::url);
    }

    @AfterAll
    static void stopUpstreams() {
        services.close();
    }

    @Test
    void setsAbsoluteQuantitiesAndSnapshotsPricesInOneCurrency() throws Exception {
        var owner = shopper("totals");
        services.product(1, "USD", "1.2345");
        services.product(2, "USD", "2.0100");
        set(owner, 1, 2).andExpect(status().isOk());
        set(owner, 1, 2).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.subtotal").value(2.469));
        set(owner, 2, 3).andExpect(jsonPath("$.subtotal").value(8.499))
                .andExpect(jsonPath("$.currency").value("USD"));
        services.product(1, "USD", "4.00");
        api.perform(get(CART).with(owner)).andExpect(jsonPath("$.subtotal").value(8.499));
        set(owner, 1, 3).andExpect(jsonPath("$.items[0].lineTotal").value(12.0))
                .andExpect(jsonPath("$.subtotal").value(18.03));
        services.product(2, "EUR", "1.00");
        set(owner, 2, 1).andExpect(status().isConflict());
        api.perform(delete(CART + "/items/1").with(owner)).andExpect(status().isNoContent());
        set(owner, 2, 1).andExpect(jsonPath("$.currency").value("EUR"));
        api.perform(delete(CART).with(owner)).andExpect(status().isNoContent());
        api.perform(delete(CART).with(owner)).andExpect(status().isNoContent());
        api.perform(get(CART).with(owner)).andExpect(jsonPath("$.subtotal").value(0))
                .andExpect(jsonPath("$.items").isEmpty()).andExpect(jsonPath("$.currency").isEmpty());
    }

    @Test
    void rejectedUpdatesPreserveTheSnapshotAndReadsAndDeletesStayLocal() throws Exception {
        var owner = shopper("outages");
        services.product(5, "USD", "7.00");
        set(owner, 5, 2).andExpect(status().isOk());
        set(owner, 5, 13).andExpect(status().isConflict());
        set(owner, 999, 1).andExpect(status().isNotFound());
        String stock = "/api/v1/inventory/availability/SKU-5";
        services.reply(stock, 404, "{}");
        set(owner, 5, 1).andExpect(status().isConflict());
        services.reply(stock, 500, "{}");
        set(owner, 5, 1).andExpect(status().isServiceUnavailable());
        services.reply(stock, 200, "{\"sku\":\"OTHER\",\"available\":12}");
        set(owner, 5, 1).andExpect(status().isServiceUnavailable());
        services.reply("/api/v1/products/5", 200, "{}");
        set(owner, 5, 1).andExpect(status().isServiceUnavailable());
        services.reply("/api/v1/products/5", 503, "{}");
        set(owner, 5, 1).andExpect(status().isServiceUnavailable());

        int calls = services.calls();
        api.perform(get(CART).with(owner)).andExpect(jsonPath("$.subtotal").value(14.0));
        api.perform(delete(CART + "/items/5").with(owner)).andExpect(status().isNoContent());
        api.perform(delete(CART + "/items/5").with(owner)).andExpect(status().isNoContent());
        api.perform(delete(CART).with(owner)).andExpect(status().isNoContent());
        assertThat(services.calls()).isEqualTo(calls);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"quantity\":0}", "{\"quantity\":-1}", "{\"quantity\":1.5}",
            "{\"quantity\":\"3\"}", "{\"quantity\":1,\"unitPrice\":0.01}"})
    void invalidRequestsFailBeforeCallingDependencies(String body) throws Exception {
        int before = services.calls();
        api.perform(put(CART + "/items/8").with(shopper("invalid")).contentType(MediaType.APPLICATION_JSON)
                .content(body)).andExpect(status().isBadRequest());
        assertThat(services.calls()).isEqualTo(before);
    }

    @Test
    void limitsAccessToTheAuthenticatedOwner() throws Exception {
        api.perform(get(CART)).andExpect(status().isUnauthorized());
        api.perform(get(CART).with(jwt())).andExpect(status().isForbidden());
        services.product(7, "INR", "12.00");
        var owner = shopper("owner");
        set(owner, 7, 1).andExpect(status().isOk());
        for (var other : List.of(shopper("someone-else"), identity("https://other.example", "owner"))) {
            api.perform(get(CART).with(other)).andExpect(jsonPath("$.items").isEmpty());
            api.perform(delete(CART + "/items/7").with(other)).andExpect(status().isNoContent());
            api.perform(delete(CART).with(other)).andExpect(status().isNoContent());
        }
        api.perform(get(CART).with(owner)).andExpect(jsonPath("$.items[0].productId").value(7));
    }

    @Test
    void checkoutSnapshotRequiresTheOrderReaderAndItsDedicatedScope() throws Exception {
        String account = UUID.randomUUID().toString();
        String snapshot = "/internal/v1/checkout-carts/" + account;
        services.product(43, "USD", "12.50");
        set(shopper(account), 43, 2).andExpect(status().isOk());
        api.perform(get(snapshot).with(shopper(account))).andExpect(status().isForbidden());
        api.perform(get(snapshot).with(shopper("commercehub-order-cart"))).andExpect(status().isForbidden());

        var reader = jwt().jwt(token -> token.issuer("https://issuer.example").subject("commercehub-order-cart"))
                .authorities(new SimpleGrantedAuthority("SCOPE_cart.checkout.read"));
        api.perform(get(snapshot).with(reader)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].productId").value(43)).andExpect(jsonPath("$.subtotal").value(25.0));
        api.perform(get(CART).with(reader)).andExpect(status().isForbidden());
    }

    @Test
    void concurrentFirstWritesCannotMixCurrenciesOrLoseDistinctItems() throws Exception {
        services.product(31, "USD", "1.00");
        services.product(32, "EUR", "1.00");
        assertThat(concurrentSets("currencies", 31, 32)).containsExactlyInAnyOrder(200, 409);
        api.perform(get(CART).with(shopper("currencies"))).andExpect(jsonPath("$.items.length()").value(1));
        services.product(32, "USD", "2.00");
        assertThat(concurrentSets("concurrent", 31, 32)).containsOnly(200);
        api.perform(get(CART).with(shopper("concurrent"))).andExpect(jsonPath("$.subtotal").value(3.0));
        assertThat(concurrentSets("same-line", 31, 31)).containsOnly(200);
        api.perform(get(CART).with(shopper("same-line"))).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.subtotal").value(1.0));
    }

    private List<Integer> concurrentSets(String subject, long first, long second) throws Exception {
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(writer(subject, first, start));
            var b = pool.submit(writer(subject, second, start));
            start.countDown();
            return List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
        }
    }

    private Callable<Integer> writer(String subject, long id, CountDownLatch start) {
        return () -> {
            start.await();
            return set(shopper(subject), id, 1).andReturn().getResponse().getStatus();
        };
    }

    private ResultActions set(RequestPostProcessor owner, long id, int quantity) throws Exception {
        return api.perform(put(CART + "/items/{id}", id).with(owner).contentType(MediaType.APPLICATION_JSON)
                .content("{\"quantity\":" + quantity + "}"));
    }

    private RequestPostProcessor shopper(String subject) {
        return identity("https://issuer.example", subject);
    }

    private RequestPostProcessor identity(String issuer, String subject) {
        return jwt().jwt(token -> token.issuer(issuer).subject(subject)).authorities(new SimpleGrantedAuthority("SCOPE_cart.self"));
    }
}
