package com.wagba.orders.common;

/** The restaurant does not exist, or it is not the caller's: the caller cannot tell which. */
public class RestaurantNotFoundException extends RuntimeException {
    public RestaurantNotFoundException() {
        super("Restaurant not found");
    }
}