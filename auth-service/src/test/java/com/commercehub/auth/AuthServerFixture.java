package com.commercehub.auth;

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT)
abstract class AuthServerFixture {

    @Container
    static final PostgreSQLContainer DATABASE = new PostgreSQLContainer("postgres:17");

    static final int AUTH_PORT = availablePort();
    static final String ISSUER = "http://127.0.0.1:" + AUTH_PORT;
    static final String USER_SECRET = "test-user-service-client-secret";
    static final String PRODUCT_SECRET = "test-product-client-secret";
    static final String INVENTORY_SECRET = "test-inventory-client-secret";
    static final String PAYMENT_WEB_SECRET = "test-payment-storefront-secret";
    static final String PAYMENT_ORDER_SECRET = "test-payment-order-service-secret";
    static final String ORDER_WEB_SECRET = "test-storefront-order-client";
    static final String CART_READER_SECRET = "test-order-cart-reader-secret";
    static final String CART_SECRET = "test-cart-service-client-secret";
    static final String NOTIFICATION_SECRET = "test-notification-recipient-secret";
    static final String ORDER_SECRET = "test-order-service-client-secret";
    static final String CALLBACK = "http://127.0.0.1:3000/callback";

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry properties) throws Exception {
        Path directory = Files.createTempDirectory("commercehub-auth-test");
        Path store = directory.resolve("signing.p12");
        directory.toFile().deleteOnExit();
        store.toFile().deleteOnExit();
        ProcessBuilder keytool = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "keytool").toString(),
                "-genkeypair", "-storetype", "PKCS12", "-keystore", store.toString(),
                "-storepass:env", "TEST_STORE_PASSWORD", "-alias", "commercehub", "-keyalg", "RSA",
                "-keysize", "2048", "-dname", "CN=CommerceHub Test", "-validity", "1");
        keytool.environment().put("TEST_STORE_PASSWORD", "test-keystore-pass");
        if (keytool.inheritIO().start().waitFor() != 0) {
            throw new IllegalStateException("Could not create the test signing key");
        }
        properties.add("server.port", () -> AUTH_PORT);
        properties.add("auth.issuer", () -> ISSUER);
        properties.add("auth.key-store", () -> store.toUri().toString());
        properties.add("auth.key-password", () -> "test-keystore-pass");
        properties.add("auth.clients.user", () -> USER_SECRET);
        properties.add("auth.clients.product", () -> PRODUCT_SECRET);
        properties.add("auth.clients.inventory", () -> INVENTORY_SECRET);
        properties.add("auth.clients.notification-recipient", () -> NOTIFICATION_SECRET);
        properties.add("auth.clients.payment-web", () -> PAYMENT_WEB_SECRET);
        properties.add("auth.clients.payment-order", () -> PAYMENT_ORDER_SECRET);
        properties.add("auth.clients.order-web", () -> ORDER_WEB_SECRET);
        properties.add("auth.clients.order-cart", () -> CART_READER_SECRET);
        properties.add("auth.clients.cart", () -> CART_SECRET);
        properties.add("auth.clients.order", () -> ORDER_SECRET);
        properties.add("auth.redirect-uri", () -> CALLBACK);
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
    }

    static int availablePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException("Could not allocate a test port", e);
        }
    }
}
