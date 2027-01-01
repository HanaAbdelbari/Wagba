package com.wagba.simulator.refund;

/** What a refund will do. Names must match the CHECK constraint on refunds.scenario. */
public enum RefundScenario {
    Success,
    Failure,
    Delayed
}