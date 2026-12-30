package com.commercehub.cart.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
@EnableConfigurationProperties(ClientProperties.class)
public class CartClientConfig {
    @Bean
    @LoadBalanced
    RestClient.Builder discoveryBuilder(ClientProperties properties) {
        return builder(properties);
    }

    @Bean
    RestClient catalogHttp(@LoadBalanced RestClient.Builder discoveryBuilder, ClientProperties properties,
                           @Value("${eureka.client.enabled}") boolean discover) {
        return discover ? discoveryBuilder.clone().baseUrl("http://product-service").build()
                : builder(properties).baseUrl(properties.productUrl()).build();
    }

    @Bean
    RestClient inventoryHttp(@LoadBalanced RestClient.Builder discoveryBuilder, ClientProperties properties,
                             @Value("${eureka.client.enabled}") boolean discover) {
        return discover ? discoveryBuilder.clone().baseUrl("http://inventory-service").build()
                : builder(properties).baseUrl(properties.inventoryUrl()).build();
    }

    private RestClient.Builder builder(ClientProperties properties) {
        var transport = new SimpleClientHttpRequestFactory();
        transport.setConnectTimeout(properties.connectTimeout());
        transport.setReadTimeout(properties.readTimeout());
        return RestClient.builder().requestFactory(transport);
    }
}
