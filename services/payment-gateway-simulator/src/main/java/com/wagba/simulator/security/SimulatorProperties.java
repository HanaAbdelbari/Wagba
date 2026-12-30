package com.wagba.simulator.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.util.UUID;

/**
 * Checked when the service starts: a wrong or lazy configuration (a short key, one key used for two
 * purposes, a webhook address that is not a web address) stops the application instead of weakening it.
 */
@ConfigurationProperties(prefix = "wagba.simulator")
public record SimulatorProperties(Merchant merchant, String developerKey) {

    public record Merchant(UUID id, String name, String apiKey, String webhookUrl, String webhookSecret) {
    }

    private static final int MIN_SECRET_LENGTH = 16;

    public SimulatorProperties {
        if (merchant == null) {
            throw new IllegalStateException("wagba.simulator.merchant.* is required");
        }
        if (merchant.id() == null) {
            throw new IllegalStateException("wagba.simulator.merchant.id is required");
        }
        if (merchant.name() == null || merchant.name().isBlank()) {
            throw new IllegalStateException("wagba.simulator.merchant.name is required");
        }
        requireLong(merchant.apiKey(), "wagba.simulator.merchant.api-key");
        requireLong(merchant.webhookSecret(), "wagba.simulator.merchant.webhook-secret");
        requireLong(developerKey, "wagba.simulator.developer-key");

        if (merchant.apiKey().equals(developerKey)) {
            throw new IllegalStateException(
                    "The merchant API key and the developer key must be different, or the merchant could use the test controls");
        }
        if (merchant.webhookSecret().equals(merchant.apiKey()) || merchant.webhookSecret().equals(developerKey)) {
            throw new IllegalStateException("The webhook secret must differ from the API key and the developer key");
        }
        requireWebUrl(merchant.webhookUrl());
    }

    private static void requireLong(String value, String name) {
        if (value == null || value.length() < MIN_SECRET_LENGTH) {
            throw new IllegalStateException(name + " must be at least " + MIN_SECRET_LENGTH + " characters long");
        }
    }

    private static void requireWebUrl(String url) {
        try {
            URI uri = URI.create(url == null ? "" : url);
            boolean web = "http".equals(uri.getScheme()) || "https".equals(uri.getScheme());
            if (web && uri.getHost() != null) {
                return;
            }
        } catch (IllegalArgumentException ignored) {
            // falls through to the error below
        }
        throw new IllegalStateException("wagba.simulator.merchant.webhook-url must be an http or https address");
    }
}