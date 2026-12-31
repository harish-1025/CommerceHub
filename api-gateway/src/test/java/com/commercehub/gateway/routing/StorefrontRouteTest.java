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
            "GET,/api/v1/products,PRODUCT,true",
            "GET,/api/v1/products/12,PRODUCT,true",
            "GET,/api/v1/categories,PRODUCT,true",
            "POST,/api/v1/orders/checkout,ORDER,false",
            "GET,/api/v1/orders,ORDER,false",
            "POST,/api/v1/payments/orders/11de73af-b0b0-4b90-a14e-ee51f755dbe4,PAYMENT,false",
            "GET,/api/v1/payments/orders/11de73af-b0b0-4b90-a14e-ee51f755dbe4,PAYMENT,false",
            "POST,/webhooks/v1/razorpay,PAYMENT,true",
            "GET,/api/v1/orders/11de73af-b0b0-4b90-a14e-ee51f755dbe4,ORDER,false",
            "GET,/api/v1/cart,CART,false",
            "PUT,/api/v1/cart/items/12,CART,false",
            "DELETE,/api/v1/cart/items/12,CART,false",
            "DELETE,/api/v1/cart,CART,false",
            "POST,/api/v1/categories,PRODUCT,false",
            "PUT,/api/v1/seller/products/12/publication,PRODUCT,false",
            "PATCH,/api/v1/users/12/status,USER,false",
            "GET,/api/v1/users/me,USER,false",
            "DELETE,/api/v1/users/me/addresses/3,USER,false",
            "POST,/api/v1/users/me/seller-profile,USER,false",
            "GET,/api/v1/inventory/availability/ABC,INVENTORY,true",
            "POST,/api/v1/inventory/stock/ABC/adjustments,INVENTORY,false"
    })
    void selectsDestinationAndAccessByMethodAndPath(String method, String path, Backend backend, boolean publicAccess) {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.method(HttpMethod.valueOf(method), path));
        var route = StorefrontRoute.find(exchange).orElseThrow();
        assertThat(route.backend()).isEqualTo(backend);
        assertThat(route.isPublic()).isEqualTo(publicAccess);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/internal/v1/reservations", "/eureka/apps", "/actuator/gateway/routes",
            "/inventory-service/internal/v1/reservations", "/api/v1/users/future-admin", "/api/v1/auth/accounts"})
    void leavesUnpublishedGetRoutesUnmatched(String path) {
        assertThat(StorefrontRoute.find(MockServerWebExchange.from(MockServerHttpRequest.get(path)))).isEmpty();
    }
}
