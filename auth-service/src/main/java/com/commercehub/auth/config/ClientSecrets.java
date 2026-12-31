package com.commercehub.auth.config;

import java.util.stream.Stream;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("auth.clients")
record ClientSecrets(
        @NotBlank @Size(min = 16, max = 72) String user,
        @NotBlank @Size(min = 16, max = 72) String product,
        @NotBlank @Size(min = 16, max = 72) String inventory,
        @NotBlank @Size(min = 16, max = 72) String order,
        @Size(min = 16, max = 72) String cart,
        @Size(min = 16, max = 72) String orderWeb,
        @Size(min = 16, max = 72) String orderCart,
        @Size(min = 16, max = 72) String paymentWeb,
        @Size(min = 16, max = 72) String paymentOrder,
        @Size(min = 16, max = 72) String notificationRecipient) {

    ClientSecrets {
        cart = optional(cart);
        orderWeb = optional(orderWeb);
        orderCart = optional(orderCart);
        paymentWeb = optional(paymentWeb);
        paymentOrder = optional(paymentOrder);
        notificationRecipient = optional(notificationRecipient);
    }

    private static String optional(String secret) {
        return "".equals(secret) ? null : secret;
    }

    @AssertTrue(message = "Each OAuth client needs a distinct secret")
    public boolean isDistinct() {
        var configured = Stream.of(user, product, inventory, order, cart, orderWeb, orderCart, paymentWeb, paymentOrder, notificationRecipient)
                .filter(java.util.Objects::nonNull).toList();
        return configured.stream().noneMatch(String::isBlank) && configured.stream().distinct().count() == configured.size();
    }

    @Override
    public String toString() {
        return "ClientSecrets[redacted]";
    }
}
