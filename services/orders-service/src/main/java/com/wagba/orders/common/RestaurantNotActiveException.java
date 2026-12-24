package com.wagba.orders.common;

public class RestaurantNotActiveException extends RuntimeException {
    public RestaurantNotActiveException() {
        super("Your restaurant is not active right now, so it cannot accept new orders. "
                + "You can still reject this order.");
    }
}