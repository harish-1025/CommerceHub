package com.commercehub.payment.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("payment.clients")
public record ClientProperties(String orderUrl, Duration connectTimeout, Duration readTimeout) {}
