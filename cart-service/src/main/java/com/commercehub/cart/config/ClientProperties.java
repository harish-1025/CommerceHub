package com.commercehub.cart.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("cart.clients")
public record ClientProperties(String productUrl, String inventoryUrl, Duration connectTimeout, Duration readTimeout) {}
