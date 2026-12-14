package com.wagba.orders.common;

/** The same Idempotency-Key arrived with a different request (409). */
public class IdempotencyKeyReusedException extends RuntimeException {
    public IdempotencyKeyReusedException() {
        super("This Idempotency-Key was already used with a different request");
    }
}