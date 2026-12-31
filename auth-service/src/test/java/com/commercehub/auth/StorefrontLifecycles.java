package com.commercehub.auth;

import java.net.http.HttpResponse;
import java.util.Map;
import java.util.UUID;

import com.commercehub.auth.entity.AccountRole;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

import static com.commercehub.auth.AuthServerFixture.*;
import static com.commercehub.auth.OAuthTestClient.*;
import static org.assertj.core.api.Assertions.assertThat;

final class StorefrontLifecycles {

    private static final String USERS = "/api/v1/users";
    private static final String ME = USERS + "/me";
    private static final String CATEGORIES = "/api/v1/categories";
    private static final String SELLER_PRODUCTS = "/api/v1/seller/products";
    private static final String PRODUCTS = "/api/v1/products";

    private final OAuthTestClient api = new OAuthTestClient();
    private final String edge;
    private final JdbcClient accounts;

    StorefrontLifecycles(String edge, JdbcClient accounts) {
        this.edge = edge;
        this.accounts = accounts;
    }

    void customerAndStaffManageProfiles() throws Exception {
        var owner = register("profile-owner", AccountRole.SELLER);
        var admin = register("profile-admin", AccountRole.STAFF);
        String self = owner.token(USER_CLIENT, USER_SECRET, "users.self seller.profile");
        String staff = admin.token(USER_CLIENT, USER_SECRET, "users.self users.admin");

        var created = json("POST", USERS, self, owner.profile("Owner"), 201);
        String target = USERS + "/" + created.required("id").asLong();
        assertThat(json("POST", USERS, self, owner.profile("Owner"), 200).required("id")).isEqualTo(created.required("id"));
        json("PUT", ME, self, owner.profile("Renamed Owner"), 200);
        assertThat(json("GET", ME, self, null, 200).required("fullName").asString()).isEqualTo("Renamed Owner");

        addresses(self);
        sellerProfile(self);

        request("GET", target, self, null, 403);
        assertThat(json("GET", target, staff, null, 200).required("email").asString()).isEqualTo(owner.email());
        json("PUT", target, staff, owner.profile("Staff Edit"), 200);
        json("PATCH", target + "/status", staff, Map.of("status", "SUSPENDED"), 200);
        String query = USERS + "?name=Staff%20Edit&status=SUSPENDED&size=1";
        var results = json("GET", query, staff, null, 200);
        assertThat(results.required("totalElements").asLong()).isEqualTo(1);
        assertThat(results.at("/content/0/id")).isEqualTo(created.required("id"));
        assertThat(results.at("/content/0/status").asString()).isEqualTo("SUSPENDED");
        request("DELETE", target, staff, null, 204);
        request("GET", target, staff, null, 404);

        json("POST", USERS, staff, admin.profile("Administrator"), 201);
        request("DELETE", ME, staff, null, 204);
        request("GET", ME, staff, null, 404);
    }

    private void addresses(String token) throws Exception {
        String addresses = ME + "/addresses";
        var address = Map.of("line1", "12 Market St", "city", "Pune", "countryCode", "IN");
        var created = request("POST", addresses, token, address, 201);
        var id = JSON.readTree(created.body()).required("id");
        String item = addresses + "/" + id.asLong();
        assertThat(created.headers().firstValue("Location")).contains(edge + item);
        assertThat(json("GET", addresses, token, null, 200).at("/0/id")).isEqualTo(id);
        json("PUT", item, token, Map.of("line1", "12 Market St", "city", "Delhi", "countryCode", "IN"), 200);
        assertThat(json("GET", item, token, null, 200).required("city").asString()).isEqualTo("Delhi");
        request("DELETE", item, token, null, 204);
        request("GET", item, token, null, 404);
    }

    private void sellerProfile(String token) throws Exception {
        String store = ME + "/seller-profile";
        var created = request("POST", store, token, Map.of("displayName", "Market Books"), 201);
        assertThat(created.headers().firstValue("Location")).contains(edge + store);
        json("PUT", store, token, Map.of("displayName", "City Books"), 200);
        assertThat(json("GET", store, token, null, 200).required("displayName").asString()).isEqualTo("City Books");
        request("DELETE", store, token, null, 204);
        request("GET", store, token, null, 404);
    }

    long sellerPublishesAndStaffStocksAProduct() throws Exception {
        var merchant = register("merchant", AccountRole.SELLER);
        var employee = register("warehouse", AccountRole.STAFF);
        String seller = merchant.token("commercehub-web-product-service", PRODUCT_SECRET, "catalog.write");
        String editor = employee.token("commercehub-web-product-service", PRODUCT_SECRET, "catalog.categories.write");
        String warehouse = employee.token("commercehub-web-inventory-service", INVENTORY_SECRET, "inventory.adjust");
        var category = Map.of("slug", "field-books", "name", "Field Books");
        request("POST", CATEGORIES, seller, category, 403);
        json("POST", CATEGORIES, editor, category, 201);
        assertThat(json("GET", CATEGORIES, null, null, 200).at("/items/0/slug").asString()).isEqualTo("field-books");

        String sku = "EDGE-GUIDE";
        var details = Map.of("name", "Field Guide", "price", 19, "currency", "USD", "category", "field-books");
        var draft = request("POST", SELLER_PRODUCTS, seller, Map.of("sku", sku, "details", details), 201);
        long id = JSON.readTree(draft.body()).required("id").asLong();
        String sellerItem = SELLER_PRODUCTS + "/" + id;
        String publicItem = PRODUCTS + "/" + id;
        assertThat(draft.headers().firstValue("Location")).contains(edge + sellerItem);
        assertThat(json("GET", sellerItem, seller, null, 200).required("status").asString()).isEqualTo("DRAFT");
        request("GET", publicItem, null, null, 404);
        json("PUT", sellerItem, seller, Map.of("name", "Trail Guide", "price", 21, "currency", "USD", "category", "field-books"), 200);
        json("PUT", sellerItem + "/publication", seller, null, 200);
        var published = json("GET", publicItem, null, null, 200);
        assertThat(published.required("name").asString()).isEqualTo("Trail Guide");
        assertThat(published.required("price").decimalValue()).isEqualByComparingTo("21");
        assertThat(published.required("status").asString()).isEqualTo("PUBLISHED");
        var search = json("GET", PRODUCTS + "?name=Trail&category=field-books&size=1", null, null, 200);
        assertThat(search.at("/items/0/id").asLong()).isEqualTo(id);

        stockLedger(sku, id, warehouse);
        return id;
    }

    record CurrencyAttempt(int checkoutHttp, int unitsAvailable, int orderCount, String orderStatus, Integer paymentHttp) {
        void verifyRejectedBeforeReservation() {
            assertThat(checkoutHttp).as("uncollectable EUR checkout: %s", this).isEqualTo(422);
            assertThat(unitsAvailable).isOne();
            assertThat(orderCount).isZero();
        }
    }

    CurrencyAttempt tryCheckoutInAnUnsupportedCurrency() throws Exception {
        var merchant = register("euro-merchant", AccountRole.SELLER);
        var employee = register("euro-warehouse", AccountRole.STAFF);
        var buyer = register("euro-buyer", AccountRole.CUSTOMER);
        String seller = merchant.token("commercehub-web-product-service", PRODUCT_SECRET, "catalog.write");
        String staff = employee.token("commercehub-web-inventory-service", INVENTORY_SECRET, "inventory.adjust");
        String cart = buyer.token("commercehub-web-cart-service", CART_SECRET, "cart.self");
        String orders = buyer.token("commercehub-web-order-service", ORDER_WEB_SECRET, "orders.self");
        String payments = buyer.token("commercehub-web-payment-service", PAYMENT_WEB_SECRET, "payments.self");
        String sku = "QA-EUR-GUIDE";
        var details = Map.of("name", "Euro Guide", "price", 12, "currency", "EUR", "category", "field-books");
        long id = json("POST", SELLER_PRODUCTS, seller, Map.of("sku", sku, "details", details), 201).required("id").asLong();
        json("PUT", SELLER_PRODUCTS + "/" + id + "/publication", seller, null, 200);
        String stock = "/api/v1/inventory/stock/" + sku;
        json("PUT", stock, staff, Map.of("productId", id), 200);
        request("POST", stock + "/adjustments", staff, Map.of("delta", 1, "reason", "Opening delivery"),
                Map.of("Idempotency-Key", UUID.randomUUID().toString()), 200);
        json("PUT", "/api/v1/cart/items/" + id, cart, Map.of("quantity", 1), 200);

        var confirmation = Map.of("currency", "EUR", "items", java.util.List.of(
                Map.of("productId", id, "quantity", 1, "unitPrice", 12)));
        var checkout = api.json("POST", edge + "/api/v1/orders/checkout", JSON.writeValueAsString(confirmation), orders,
                Map.of("Idempotency-Key", UUID.randomUUID().toString()));
        // Collect the shopper-visible effects before checking the acceptance criteria.
        String orderStatus = null;
        Integer paymentHttp = null;
        if (checkout.statusCode() >= 200 && checkout.statusCode() < 300) {
            var order = JSON.readTree(checkout.body());
            String orderId = order.required("id").asString();
            var deadline = java.time.Instant.now().plusSeconds(30);
            while (order.required("status").asString().equals("PENDING_RESERVATION") && java.time.Instant.now().isBefore(deadline)) {
                Thread.sleep(500);
                order = json("GET", "/api/v1/orders/" + orderId, orders, null, 200);
            }
            orderStatus = order.required("status").asString();
            paymentHttp = api.json("POST", edge + "/api/v1/payments/orders/" + orderId, null, payments).statusCode();
        }
        int available = json("GET", "/api/v1/inventory/availability/" + sku, null, null, 200).required("available").asInt();
        int count = json("GET", "/api/v1/orders", orders, null, 200).size();
        return new CurrencyAttempt(checkout.statusCode(), available, count, orderStatus, paymentHttp);
    }

    private void stockLedger(String sku, long productId, String staff) throws Exception {
        String stock = "/api/v1/inventory/stock/" + sku;
        var initial = json("PUT", stock, staff, Map.of("productId", productId), 200);
        assertThat(initial.required("available").asInt()).isZero();
        String adjustments = stock + "/adjustments";
        var headers = Map.of("Idempotency-Key", UUID.randomUUID().toString());
        var delivery = Map.of("delta", 7, "reason", "Opening delivery");
        request("POST", adjustments, staff, delivery, 400);
        var receipt = request("POST", adjustments, staff, delivery, headers, 200);
        var replay = request("POST", adjustments, staff, delivery, headers, 200);
        assertThat(JSON.readTree(replay.body())).isEqualTo(JSON.readTree(receipt.body()));
        request("POST", adjustments, staff, Map.of("delta", 8, "reason", "Opening delivery"), headers, 409);
        var movements = json("GET", stock + "/movements", staff, null, 200);
        assertThat(movements.size()).isEqualTo(1);
        assertThat(movements.at("/0/type").asString()).isEqualTo("ADJUST");
        assertThat(movements.at("/0/onHandAfter").asInt()).isEqualTo(7);
        var available = json("GET", "/api/v1/inventory/availability/" + sku, null, null, 200);
        assertThat(available.required("available").asInt()).isEqualTo(7);
    }

    private Account register(String label, AccountRole role) throws Exception {
        String email = label + "@example.org";
        var identity = json("POST", "/api/v1/auth/accounts", null, Map.of("email", email, "password", PASSWORD), 201);
        // Match the supported operator provisioning flow in the isolated Auth database.
        int assigned = accounts.sql("UPDATE accounts SET role = ? WHERE id = ?")
                .param(role.name()).param(UUID.fromString(identity.required("id").asString())).update();
        assertThat(assigned).isEqualTo(1);
        return new Account(email, new OAuthTestClient());
    }

    private record Account(String email, OAuthTestClient browser) {

        String token(String client, String secret, String scopes) throws Exception {
            return body(browser.signIn(email, client, secret, scopes), 200).required("access_token").asString();
        }

        Map<String, String> profile(String name) {
            return Map.of("fullName", name, "email", email, "phoneNumber", "+919876543210");
        }
    }

    private JsonNode json(String method, String path, String token, Object payload, int expected) throws Exception {
        return JSON.readTree(request(method, path, token, payload, expected).body());
    }

    private HttpResponse<String> request(String method, String path, String token, Object payload, int expected)
            throws Exception {
        return request(method, path, token, payload, Map.of(), expected);
    }

    private HttpResponse<String> request(String method, String path, String token, Object payload,
                                         Map<String, String> headers, int expected) throws Exception {
        String body = payload == null ? null : JSON.writeValueAsString(payload);
        var response = api.json(method, edge + path, body, token, headers);
        assertThat(response.statusCode()).as("%s %s", method, path).isEqualTo(expected);
        return response;
    }
}
