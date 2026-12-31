package com.commercehub.payment.config;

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
@EnableConfigurationProperties({ClientProperties.class, RazorpaySettings.class})
public class PaymentClientConfig {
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
    RestClient orderHttp(@LoadBalanced RestClient.Builder discoveryBuilder, ClientProperties properties,
                         @Value("${eureka.client.enabled}") boolean discover) {
        return discover ? discoveryBuilder.baseUrl("http://order-service").build()
                : builder(properties).baseUrl(properties.orderUrl()).build();
    }

    @Bean
    RestClient razorpayHttp(ClientProperties properties, RazorpaySettings settings) {
        return builder(properties).baseUrl(settings.apiUrl())
                .defaultHeaders(h -> h.setBasicAuth(settings.keyId(), settings.keySecret())).build();
    }

    private RestClient.Builder builder(ClientProperties properties) {
        var transport = new SimpleClientHttpRequestFactory();
        transport.setConnectTimeout(properties.connectTimeout());
        transport.setReadTimeout(properties.readTimeout());
        return RestClient.builder().requestFactory(transport);
    }
}
