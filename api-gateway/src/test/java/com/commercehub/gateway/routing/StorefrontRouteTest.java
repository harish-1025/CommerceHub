package com.commercehub.gateway.routing;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;

import static org.assertj.core.api.Assertions.assertThat;

class StorefrontRouteTest {

    @ParameterizedTest
    @CsvSource({
            "POST,/api/v1/auth/accounts,AUTH,true",
            "DELETE,/api/v1/cart,CART,false",
            "GET,/api/v1/cart,CART,false",
            "DELETE,/api/v1/cart/items/12,CART,false",
            "PUT,/api/v1/cart/items/12,CART,false",
            "GET,/api/v1/categories,PRODUCT,true",
            "POST,/api/v1/categories,PRODUCT,false",
            "GET,/api/v1/inventory/availability/ABC,INVENTORY,true",
            "PUT,/api/v1/inventory/stock/ABC,INVENTORY,false",
            "POST,/api/v1/inventory/stock/ABC/adjustments,INVENTORY,false",
            "GET,/api/v1/inventory/stock/ABC/movements,INVENTORY,false",
            "GET,/api/v1/orders,ORDER,false",
            "GET,/api/v1/orders/11de73af-b0b0-4b90-a14e-ee51f755dbe4,ORDER,false",
            "POST,/api/v1/orders/checkout,ORDER,false",
            "GET,/api/v1/payments/orders/11de73af-b0b0-4b90-a14e-ee51f755dbe4,PAYMENT,false",
            "POST,/api/v1/payments/orders/11de73af-b0b0-4b90-a14e-ee51f755dbe4,PAYMENT,false",
            "GET,/api/v1/products,PRODUCT,true",
            "GET,/api/v1/products/12,PRODUCT,true",
            "POST,/api/v1/seller/products,PRODUCT,false",
            "GET,/api/v1/seller/products/12,PRODUCT,false",
            "PUT,/api/v1/seller/products/12,PRODUCT,false",
            "PUT,/api/v1/seller/products/12/publication,PRODUCT,false",
            "GET,/api/v1/users,USER,false",
            "POST,/api/v1/users,USER,false",
            "DELETE,/api/v1/users/12,USER,false",
            "GET,/api/v1/users/12,USER,false",
            "PUT,/api/v1/users/12,USER,false",
            "PATCH,/api/v1/users/12/status,USER,false",
            "DELETE,/api/v1/users/me,USER,false",
            "GET,/api/v1/users/me,USER,false",
            "PUT,/api/v1/users/me,USER,false",
            "GET,/api/v1/users/me/addresses,USER,false",
            "POST,/api/v1/users/me/addresses,USER,false",
            "DELETE,/api/v1/users/me/addresses/12,USER,false",
            "GET,/api/v1/users/me/addresses/12,USER,false",
            "PUT,/api/v1/users/me/addresses/12,USER,false",
            "DELETE,/api/v1/users/me/seller-profile,USER,false",
            "GET,/api/v1/users/me/seller-profile,USER,false",
            "POST,/api/v1/users/me/seller-profile,USER,false",
            "PUT,/api/v1/users/me/seller-profile,USER,false",
            "POST,/webhooks/v1/razorpay,PAYMENT,true"
    })
    void selectsDestinationAndAccessByMethodAndPath(String method, String path, Backend backend, boolean publicAccess) {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.method(HttpMethod.valueOf(method), path));
        var route = StorefrontRoute.find(exchange).orElseThrow();
        assertThat(route.backend()).isEqualTo(backend);
        assertThat(route.isPublic()).isEqualTo(publicAccess);
    }

    @ParameterizedTest
    @CsvSource({
            "GET,/internal/v1/checkout-carts/11de73af-b0b0-4b90-a14e-ee51f755dbe4",
            "GET,/internal/v1/notification-recipients/11de73af-b0b0-4b90-a14e-ee51f755dbe4",
            "GET,/internal/v1/payment-orders/11de73af-b0b0-4b90-a14e-ee51f755dbe4",
            "PUT,/internal/v1/payment-orders/11de73af-b0b0-4b90-a14e-ee51f755dbe4",
            "POST,/internal/v1/reservations",
            "GET,/internal/v1/reservations/11de73af-b0b0-4b90-a14e-ee51f755dbe4",
            "PUT,/internal/v1/reservations/11de73af-b0b0-4b90-a14e-ee51f755dbe4/commit",
            "PUT,/internal/v1/reservations/11de73af-b0b0-4b90-a14e-ee51f755dbe4/release"
    })
    void keepsInternalOperationsOffTheGateway(String method, String path) {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.method(HttpMethod.valueOf(method), path));
        assertThat(StorefrontRoute.find(exchange)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/eureka/apps", "/actuator/gateway/routes",
            "/inventory-service/internal/v1/reservations", "/api/v1/users/future-admin", "/api/v1/auth/accounts"})
    void leavesUnpublishedGetRoutesUnmatched(String path) {
        assertThat(StorefrontRoute.find(MockServerWebExchange.from(MockServerHttpRequest.get(path)))).isEmpty();
    }
}
