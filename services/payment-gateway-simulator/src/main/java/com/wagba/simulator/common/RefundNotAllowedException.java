package com.wagba.simulator.common;

/** The payment cannot be refunded (it did not succeed) or the amount is more than what is left to refund. */
public class RefundNotAllowedException extends RuntimeException {
    public RefundNotAllowedException(String message) {
        super(message);
    }
}