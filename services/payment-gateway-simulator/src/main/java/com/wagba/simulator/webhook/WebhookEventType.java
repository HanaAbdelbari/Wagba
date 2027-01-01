package com.wagba.simulator.webhook;

/** The text of each type is what the merchant receives and what the CHECK constraint on webhook_events allows. */
public enum WebhookEventType {
    PAYMENT_SUCCEEDED("payment_intent.succeeded"),
    PAYMENT_FAILED("payment_intent.failed"),
    PAYMENT_TIMED_OUT("payment_intent.timed_out"),
    REFUND_SUCCEEDED("refund.succeeded"),
    REFUND_FAILED("refund.failed");

    private final String value;

    WebhookEventType(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }

    public boolean isRefund() {
        return value.startsWith("refund.");
    }

    public static WebhookEventType fromValue(String value) {
        for (WebhookEventType type : values()) {
            if (type.value.equals(value)) {
                return type;
            }
        }
        throw new IllegalArgumentException("Unknown webhook event type: " + value);
    }
}