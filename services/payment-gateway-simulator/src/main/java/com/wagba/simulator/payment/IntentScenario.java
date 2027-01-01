package com.wagba.simulator.payment;

/** What a payment will do. Names must match the CHECK constraint on payment_intents.scenario. */
public enum IntentScenario {
    //expected behaviour
    Success,
    Decline,
    Delayed,
    Timeout,
    NeverResolves,
    DuplicateWebhook,
    LateWebhook
}