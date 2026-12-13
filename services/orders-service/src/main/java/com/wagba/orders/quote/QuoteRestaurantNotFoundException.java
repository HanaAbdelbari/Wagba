package com.wagba.orders.quote;

import java.util.UUID;

public class QuoteRestaurantNotFoundException extends RuntimeException {
    public QuoteRestaurantNotFoundException(UUID restaurantId) {
        super("Restaurant not found");
    }
}