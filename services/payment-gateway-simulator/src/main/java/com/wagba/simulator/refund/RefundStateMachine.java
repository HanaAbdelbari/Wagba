package com.wagba.simulator.refund;

import com.wagba.simulator.common.IllegalTransitionException;

public final class RefundStateMachine {

    private RefundStateMachine() {
    }

    /** A refund waits (Pending) and then succeeds or fails. A failed refund is final: ask again with a new one. */
    public static boolean canMove(RefundStatus from, RefundStatus to) {
        return from == RefundStatus.Pending && (to == RefundStatus.Succeeded || to == RefundStatus.Failed);
    }

    public static void requireMove(RefundStatus from, RefundStatus to) {
        if (!canMove(from, to)) {
            throw new IllegalTransitionException("A refund that is " + from + " cannot become " + to);
        }
    }
}