package com.wagba.orders.quote;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;

@Configuration
@EnableConfigurationProperties(RestaurantPortalProperties.class)
public class CatalogClientConfig {

    @Bean
    public CatalogClient catalogClient(RestaurantPortalProperties props, JsonMapper jsonMapper, Clock clock) {
        return new RestaurantPortalCatalogClient(props, jsonMapper, clock);
    }
}