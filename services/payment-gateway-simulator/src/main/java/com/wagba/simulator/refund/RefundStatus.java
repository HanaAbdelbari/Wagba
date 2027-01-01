package com.wagba.simulator.refund;

/** Names must match the CHECK constraint on refunds.status. */
public enum RefundStatus {
    Pending,
    Succeeded,
    Failed;

    public boolean isFinal() {
        return this != Pending;
    }
}