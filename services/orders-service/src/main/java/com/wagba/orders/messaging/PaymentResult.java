package com.wagba.orders.messaging;

import java.util.UUID;

/**
 * What matters from a payment event. amountMinor and currency are set only for a success.
 * failureCode and failureMessage may be null even for a failure.
 */
public record PaymentResult(UUID eventId, Type type, UUID orderId, UUID paymentId, Long amountMinor,
                            String currency, String failureCode, String failureMessage, UUID correlationId) {

    public enum Type {SUCCEEDED, FAILED}

    public boolean succeeded() {
        return type == Type.SUCCEEDED;
    }
}