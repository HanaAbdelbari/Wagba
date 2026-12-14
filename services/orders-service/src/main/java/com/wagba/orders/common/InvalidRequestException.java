package com.wagba.orders.common;

/** A rule that bean validation cannot express (400). */
public class InvalidRequestException extends RuntimeException {
    public InvalidRequestException(String message) {
        super(message);
    }
}