package com.wagba.restaurants.messaging;

/** The message itself is wrong, so trying again cannot help: it goes straight to the dead-letter queue. */
public class InvalidEventException extends RuntimeException {
    public InvalidEventException(String message) {
        super(message);
    }
}