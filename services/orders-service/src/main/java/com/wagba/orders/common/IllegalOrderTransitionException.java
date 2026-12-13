package com.wagba.orders.common;

public class IllegalOrderTransitionException extends RuntimeException {
    public IllegalOrderTransitionException(String message) {
        super(message);
    }
}