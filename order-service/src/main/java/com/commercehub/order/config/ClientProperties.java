package com.commercehub.order.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("order.clients")
public record ClientProperties(String cartUrl, String productUrl, String inventoryUrl, Duration connectTimeout, Duration readTimeout) {}
