package com.wagba.orders.order;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "wagba.orders")
public record OrderSettings(
        @DefaultValue("0") long deliveryFeeMinor,
        @DefaultValue("EGP") String deliveryFeeCurrency,
        @DefaultValue("15") int paymentWindowMinutes
) {
    public OrderSettings {
        if (deliveryFeeMinor < 0) {
            throw new IllegalStateException("wagba.orders.delivery-fee-minor cannot be negative");
        }
        if (deliveryFeeCurrency == null || !deliveryFeeCurrency.matches("[A-Z]{3}")) {
            throw new IllegalStateException("wagba.orders.delivery-fee-currency must be a 3-letter code");
        }
        if (paymentWindowMinutes < 1 || paymentWindowMinutes > 1440) {
            throw new IllegalStateException("wagba.orders.payment-window-minutes must be between 1 and 1440");
        }
    }
}