package com.wagba.orders.common;

/** The order does not exist, or it belongs to somebody else: the caller cannot tell which.to hide order id. */
public class OrderNotFoundException extends RuntimeException {
    public OrderNotFoundException() {
        super("Order not found");
    }
}