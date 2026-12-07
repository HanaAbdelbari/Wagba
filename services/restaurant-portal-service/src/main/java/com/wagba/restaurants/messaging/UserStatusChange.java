package com.wagba.restaurants.messaging;

import java.util.UUID;

/** What matters from a UserStatusChanged event. correlationId may be null. */
public record UserStatusChange(UUID eventId, UUID userId, boolean suspended, int version, UUID correlationId) {
}