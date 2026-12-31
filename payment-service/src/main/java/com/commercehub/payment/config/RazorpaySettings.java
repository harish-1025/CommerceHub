package com.commercehub.payment.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("payment.razorpay")
public record RazorpaySettings(@NotBlank String apiUrl, @Pattern(regexp = "rzp_test_.+") @NotBlank String keyId,
                              @NotBlank String keySecret, @NotBlank String webhookSecret) {
    @Override
    public String toString() {
        return "RazorpaySettings[test mode]";
    }
}
