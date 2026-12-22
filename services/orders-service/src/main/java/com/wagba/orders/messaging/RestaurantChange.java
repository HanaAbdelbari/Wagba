package com.wagba.orders.messaging;

import java.util.UUID;

/** What matters from a restaurant event. ownerSuspended is null when the event did not say. */
public record RestaurantChange(UUID eventId, UUID restaurantId, UUID ownerUserId, String name, String currency,
                               String status, boolean acceptingOrders, Boolean ownerSuspended, int version,
                               UUID correlationId) {
}