package com.commercehub.inventory.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class InventoryConfig {
    @Bean
    Clock inventoryClock() {
        return Clock.systemUTC();
    }
}
