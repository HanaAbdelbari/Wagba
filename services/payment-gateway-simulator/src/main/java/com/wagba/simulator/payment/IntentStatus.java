package com.wagba.simulator.payment;

/** Names must match the CHECK constraint on payment_intents.status. */
public enum IntentStatus {
    RequiresProcessing,
    Processing,
    Succeeded,
    Failed,
    TimedOut;

    /** The payment has its result and nothing can change it any more. */
    public boolean isFinal() {
        return this == Succeeded || this == Failed || this == TimedOut;
    }
}