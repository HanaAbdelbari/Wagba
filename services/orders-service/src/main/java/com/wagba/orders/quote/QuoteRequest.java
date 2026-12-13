package com.wagba.orders.quote;

import java.util.List;
import java.util.UUID;

/** What the customer picked. No prices and no names: restaurant-portal supplies them. */
public record QuoteRequest(UUID restaurantId, List<Line> items) {

    public record Line(UUID itemId, int quantity, List<UUID> optionIds) {
    }
}