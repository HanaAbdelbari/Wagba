package com.wagba.restaurants.messaging;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.UUID;

/** Reads the envelope published by users-service and checks every field the handler relies on. */
@Component
@RequiredArgsConstructor
public class UserStatusEventParser {

    private static final String EXPECTED_TYPE = "UserStatusChanged";

    private final JsonMapper jsonMapper;

    public UserStatusChange parse(byte[] body) {
        Map<?, ?> root;
        try {
            root = jsonMapper.readValue(body, Map.class);
        } catch (RuntimeException e) {
            throw new InvalidEventException("The message body is not a JSON object");
        }
        if (root == null) {
            throw new InvalidEventException("The message body is empty");
        }

        if (!EXPECTED_TYPE.equals(string(root, "eventType"))) {
            throw new InvalidEventException("Unexpected eventType: " + root.get("eventType"));
        }
        UUID eventId = requiredUuid(root, "eventId");

        if (!(root.get("payload") instanceof Map<?, ?> payload)) {
            throw new InvalidEventException("Missing payload");
        }
        UUID userId = requiredUuid(payload, "userId");

        String status = string(payload, "status");
        boolean suspended;
        if ("Suspended".equals(status)) {
            suspended = true;
        } else if ("Active".equals(status)) {
            suspended = false;
        } else {
            throw new InvalidEventException("Unknown status: " + status);
        }

        if (!(root.get("aggregateVersion") instanceof Number n)
                || n.longValue() < 0 || n.longValue() > Integer.MAX_VALUE
                || n.doubleValue() != n.longValue()) {
            throw new InvalidEventException("aggregateVersion must be a non-negative integer");
        }

        return new UserStatusChange(eventId, userId, suspended, n.intValue(), optionalUuid(root, "correlationId"));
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

    /** A bad correlation id must not lose the event: it is only used for tracing. */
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