package com.wagba.simulator.common;

/** A payment, refund or notification was asked to move where the rules do not allow. */
public class IllegalTransitionException extends RuntimeException {
    public IllegalTransitionException(String message) {
        super(message);
    }
}