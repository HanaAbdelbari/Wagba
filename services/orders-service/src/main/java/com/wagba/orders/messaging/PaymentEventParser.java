package com.wagba.orders.messaging;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Reads the envelope published by Payments Service and checks every field the handler relies on. */
@Component
@RequiredArgsConstructor
public class PaymentEventParser {

    private static final int MAX_CODE = 100;
    private static final int MAX_MESSAGE = 300;

    private final JsonMapper jsonMapper;

    /**
     * Empty means "a payment event this service has no use for": it is consumed and forgotten.
     * An invalid message throws InvalidEventException.
     */
    public Optional<PaymentResult> parse(byte[] body) {
        Map<?, ?> root;
        try {
            root = jsonMapper.readValue(body, Map.class);
        } catch (RuntimeException e) {
            throw new InvalidEventException("The message body is not a JSON object");
        }
        if (root == null) {
            throw new InvalidEventException("The message body is empty");
        }

        String eventType = string(root, "eventType");
        if (eventType == null) {
            throw new InvalidEventException("Missing eventType");
        }
        PaymentResult.Type type;
        switch (eventType) {
            case "PaymentSucceeded" -> type = PaymentResult.Type.SUCCEEDED;
            case "PaymentFailed" -> type = PaymentResult.Type.FAILED;
            default -> {
                return Optional.empty(); // a newer kind of event: it must never fill the dead-letter queue
            }
        }

        UUID eventId = requiredUuid(root, "eventId");
        if (!(root.get("payload") instanceof Map<?, ?> payload)) {
            throw new InvalidEventException("Missing payload");
        }
        UUID orderId = requiredUuid(payload, "orderId");
        UUID paymentId = requiredUuid(payload, "paymentId");
        UUID aggregateId = optionalUuid(root, "aggregateId");
        if (aggregateId != null && !aggregateId.equals(paymentId)) {
            throw new InvalidEventException("aggregateId and payload.paymentId differ");
        }

        Long amount = null;
        String currency = null;
        if (type == PaymentResult.Type.SUCCEEDED) {
            if (!(payload.get("amountMinor") instanceof Number n)
                    || n.doubleValue() != n.longValue() || n.longValue() <= 0) {
                throw new InvalidEventException("amountMinor must be a positive whole number");
            }
            amount = n.longValue();
            currency = string(payload, "currency");
            if (currency == null || !currency.matches("[A-Z]{3}")) {
                throw new InvalidEventException("currency must be a 3-letter code");
            }
        }

        return Optional.of(new PaymentResult(eventId, type, orderId, paymentId, amount, currency,
                limit(string(payload, "failureCode"), MAX_CODE),
                limit(string(payload, "failureMessage"), MAX_MESSAGE),
                optionalUuid(root, "correlationId")));
    }

    private static String string(Map<?, ?> map, String key) {
        return map.get(key) instanceof String s ? s : null;
    }

    private static String limit(String value, int max) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
    }

    private static UUID requiredUuid(Map<?, ?> map, String key) {
        String value = string(map, key);
        if (value == null) {
            throw new InvalidEventException("Missing field: " + key);
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            throw new InvalidEventException("Not a UUID: " + key);
        }
    }

    /** A bad value must not lose the event: it is only used for checks and tracing. */
    private static UUID optionalUuid(Map<?, ?> map, String key) {
        String value = string(map, key);
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}