package com.commercehub.order.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Scope;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
@EnableConfigurationProperties(ClientProperties.class)
public class OrderClientConfig {
    // Eureka calls the configured registry URL directly, including before any service has registered.
    @Bean
    @Primary
    @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
    RestClient.Builder directBuilder() {
        return RestClient.builder();
    }

    @Bean
    @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
    @LoadBalanced
    RestClient.Builder discoveryBuilder(ClientProperties properties) {
        return builder(properties);
    }

    @Bean
    RestClient cartHttp(@LoadBalanced RestClient.Builder discoveryBuilder, ClientProperties properties,
                        @Value("${eureka.client.enabled}") boolean discover) {
        return discover ? discoveryBuilder.baseUrl("http://cart-service").build()
                : builder(properties).baseUrl(properties.cartUrl()).build();
    }

    @Bean
    RestClient catalogHttp(@LoadBalanced RestClient.Builder discoveryBuilder, ClientProperties properties,
                           @Value("${eureka.client.enabled}") boolean discover) {
        return discover ? discoveryBuilder.baseUrl("http://product-service").build()
                : builder(properties).baseUrl(properties.productUrl()).build();
    }

    @Bean
    RestClient inventoryHttp(@LoadBalanced RestClient.Builder discoveryBuilder, ClientProperties properties,
                             @Value("${eureka.client.enabled}") boolean discover) {
        return discover ? discoveryBuilder.baseUrl("http://inventory-service").build()
                : builder(properties).baseUrl(properties.inventoryUrl()).build();
    }

    private RestClient.Builder builder(ClientProperties properties) {
        var transport = new SimpleClientHttpRequestFactory();
        transport.setConnectTimeout(properties.connectTimeout());
        transport.setReadTimeout(properties.readTimeout());
        return RestClient.builder().requestFactory(transport);
    }
}
