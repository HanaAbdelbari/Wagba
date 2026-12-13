package com.wagba.orders.quote;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "wagba.restaurant-portal")
public record RestaurantPortalProperties(
        String baseUrl,
        String apiKey,
        @DefaultValue("2000") long connectTimeoutMs,
        @DefaultValue("5000") long readTimeoutMs,
        @DefaultValue("3") int maxAttempts,
        @DefaultValue({"200", "600"}) long[] retryBackoffMs,
        @DefaultValue("5") int breakerFailureThreshold,
        @DefaultValue("30000") long breakerOpenMs
) {
}