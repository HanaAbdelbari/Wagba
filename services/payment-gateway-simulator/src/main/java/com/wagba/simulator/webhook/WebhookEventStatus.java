package com.wagba.simulator.webhook;

/** Names must match the CHECK constraint on webhook_events.status. */
public enum WebhookEventStatus {
    Pending,
    Delivered,
    Failed
}