package com.wagba.restaurants.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "wagba.internal")
public record InternalApiProperties(String apiKey) {
}