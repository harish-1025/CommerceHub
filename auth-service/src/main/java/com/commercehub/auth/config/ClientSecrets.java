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
        @NotBlank @Size(min = 16, max = 72) String order) {

    @AssertTrue(message = "Each OAuth client needs a distinct secret")
    public boolean isDistinct() {
        return Stream.of(user, product, inventory, order).distinct().count() == 4;
    }

    @Override
    public String toString() {
        return "ClientSecrets[redacted]";
    }
}
