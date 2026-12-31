package com.commercehub.gateway.routing;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import org.springframework.http.HttpMethod;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import static com.commercehub.gateway.routing.Backend.*;
import static com.commercehub.gateway.routing.StorefrontRoute.Access.*;
import static org.springframework.http.HttpMethod.*;

public enum StorefrontRoute {
    SIGN_UP(AUTH, PUBLIC, POST, "/api/v1/auth/accounts"),
    CATALOG(PRODUCT, PUBLIC, GET, "/api/v1/products", "/api/v1/products/{id:[0-9]+}", "/api/v1/categories"),
    AVAILABILITY(INVENTORY, PUBLIC, GET, "/api/v1/inventory/availability/{sku}"),

    READ_USERS(USER, BEARER, GET, "/api/v1/users", "/api/v1/users/me", "/api/v1/users/{id:[0-9]+}",
            "/api/v1/users/me/addresses", "/api/v1/users/me/addresses/{id:[0-9]+}", "/api/v1/users/me/seller-profile"),
    CREATE_USER_DATA(USER, BEARER, POST, "/api/v1/users", "/api/v1/users/me/addresses", "/api/v1/users/me/seller-profile"),
    UPDATE_USER_DATA(USER, BEARER, PUT, "/api/v1/users/me", "/api/v1/users/{id:[0-9]+}",
            "/api/v1/users/me/addresses/{id:[0-9]+}", "/api/v1/users/me/seller-profile"),
    DELETE_USER_DATA(USER, BEARER, DELETE, "/api/v1/users/me", "/api/v1/users/{id:[0-9]+}",
            "/api/v1/users/me/addresses/{id:[0-9]+}", "/api/v1/users/me/seller-profile"),
    USER_STATUS(USER, BEARER, PATCH, "/api/v1/users/{id:[0-9]+}/status"),

    CREATE_CATALOG_DATA(PRODUCT, BEARER, POST, "/api/v1/categories", "/api/v1/seller/products"),
    SELLER_PRODUCT(PRODUCT, BEARER, GET, "/api/v1/seller/products/{id:[0-9]+}"),
    UPDATE_PRODUCT(PRODUCT, BEARER, PUT, "/api/v1/seller/products/{id:[0-9]+}", "/api/v1/seller/products/{id:[0-9]+}/publication"),

    START_PAYMENT(PAYMENT, BEARER, POST, "/api/v1/payments/orders/{id:[0-9a-fA-F-]+}"),
    READ_PAYMENT(PAYMENT, BEARER, GET, "/api/v1/payments/orders/{id:[0-9a-fA-F-]+}"),
    RAZORPAY_WEBHOOK(PAYMENT, PUBLIC, POST, "/webhooks/v1/razorpay"),

    CHECKOUT(ORDER, BEARER, POST, "/api/v1/orders/checkout"),
    READ_ORDERS(ORDER, BEARER, GET, "/api/v1/orders", "/api/v1/orders/{id:[0-9a-fA-F-]+}"),

    READ_CART(CART, BEARER, GET, "/api/v1/cart"),
    SET_CART_ITEM(CART, BEARER, PUT, "/api/v1/cart/items/{productId:[0-9]+}"),
    REMOVE_CART_DATA(CART, BEARER, DELETE, "/api/v1/cart", "/api/v1/cart/items/{productId:[0-9]+}"),

    STOCK_SETUP(INVENTORY, BEARER, PUT, "/api/v1/inventory/stock/{sku}"),
    STOCK_ADJUSTMENT(INVENTORY, BEARER, POST, "/api/v1/inventory/stock/{sku}/adjustments"),
    STOCK_MOVEMENTS(INVENTORY, BEARER, GET, "/api/v1/inventory/stock/{sku}/movements");

    public enum Access { PUBLIC, BEARER }

    private final Backend backend;
    private final Access access;
    private final HttpMethod method;
    private final List<PathPattern> paths;

    StorefrontRoute(Backend backend, Access access, HttpMethod method, String... paths) {
        this.backend = backend;
        this.access = access;
        this.method = method;
        this.paths = Arrays.stream(paths).map(PathPatternParser.defaultInstance::parse).toList();
    }

    public Backend backend() {
        return backend;
    }

    public boolean isPublic() {
        return access == PUBLIC;
    }

    public boolean matches(ServerWebExchange exchange) {
        var request = exchange.getRequest();
        return method.equals(request.getMethod())
                && paths.stream().anyMatch(path -> path.matches(request.getPath().pathWithinApplication()));
    }

    public static Optional<StorefrontRoute> find(ServerWebExchange exchange) {
        return Arrays.stream(values()).filter(route -> route.matches(exchange)).findFirst();
    }
}
