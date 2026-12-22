package com.wagba.orders.messaging;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
//the gate to validate events before going into business logic
/** Reads the envelope published by restaurant-portal and checks every field the handler relies on. */
@Component
@RequiredArgsConstructor
public class RestaurantEventParser {

    /** Events that carry the full picture of a restaurant. */
    static final Set<String> KNOWN_TYPES = Set.of(
            "RestaurantSubmitted", "RestaurantUpdated", "RestaurantAvailabilityChanged",
            "RestaurantApproved", "RestaurantRejected", "RestaurantSuspended", "RestaurantReactivated",
            "RestaurantVisibilityChanged", "RestaurantSnapshot");

    private static final Set<String> STATUSES = Set.of("Pending", "Approved", "Rejected", "Suspended");

    private final JsonMapper jsonMapper;

    /**
     * Empty means "a restaurant event this service has no use for": it is consumed and forgotten.
     * An invalid message throws InvalidEventException.
     */
    public Optional<RestaurantChange> parse(byte[] body) {
        Map<?, ?> root;
        try {
            root = jsonMapper.readValue(body, Map.class);
        } catch (RuntimeException e) {
            throw new InvalidEventException("The message body is not a JSON object");
        }
        if (root == null) {
            throw new InvalidEventException("The message body is empty");
        }

        String type = string(root, "eventType");
        if (type == null) {
            throw new InvalidEventException("Missing eventType");
        }
        if (!KNOWN_TYPES.contains(type)) {
            return Optional.empty(); // a newer kind of event: a new type must never fill the dead-letter queue
        }

        UUID eventId = requiredUuid(root, "eventId");
        if (!(root.get("payload") instanceof Map<?, ?> payload)) {
            throw new InvalidEventException("Missing payload");
        }

        UUID restaurantId = requiredUuid(payload, "restaurantId");
        UUID aggregateId = optionalUuid(root, "aggregateId");
        if (aggregateId != null && !aggregateId.equals(restaurantId)) {
            throw new InvalidEventException("aggregateId and payload.restaurantId differ");
        }
        UUID ownerUserId = requiredUuid(payload, "ownerUserId");

        String name = string(payload, "name");
        if (name == null || name.isBlank() || name.length() > 150) {
            throw new InvalidEventException("name is missing or longer than 150 characters");
        }
        String currency = string(payload, "currency");
        if (currency == null || !currency.matches("[A-Z]{3}")) {
            throw new InvalidEventException("currency must be a 3-letter code");
        }
        String status = string(payload, "status");
        if (status == null || !STATUSES.contains(status)) {
            throw new InvalidEventException("Unknown status: " + status);
        }
        if (!(payload.get("acceptingOrders") instanceof Boolean acceptingOrders)) {
            throw new InvalidEventException("acceptingOrders must be true or false");
        }

        Boolean ownerSuspended = null;
        Object flag = payload.get("ownerSuspended");
        if (flag instanceof Boolean b) {
            ownerSuspended = b;
        } else if (flag != null) {
            throw new InvalidEventException("ownerSuspended must be true or false");
        }

        if (!(root.get("aggregateVersion") instanceof Number n)
                || n.longValue() < 0 || n.longValue() > Integer.MAX_VALUE
                || n.doubleValue() != n.longValue()) {
            throw new InvalidEventException("aggregateVersion must be a non-negative integer");
        }

        return Optional.of(new RestaurantChange(eventId, restaurantId, ownerUserId, name, currency, status,
                acceptingOrders, ownerSuspended, n.intValue(), optionalUuid(root, "correlationId")));
    }

    private static String string(Map<?, ?> map, String key) {
        return map.get(key) instanceof String s ? s : null;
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