package com.wagba.simulator.payment;

import com.wagba.simulator.common.IllegalTransitionException;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/** The one rulebook for payment statuses. A final status has no way out. */
public final class IntentStateMachine {

    private static final Map<IntentStatus, Set<IntentStatus>> MOVES = Map.of(
            // a scenario that needs time goes through Processing, an immediate one goes straight to its result
            IntentStatus.RequiresProcessing, EnumSet.of(IntentStatus.Processing, IntentStatus.Succeeded,
                    IntentStatus.Failed, IntentStatus.TimedOut),
            IntentStatus.Processing, EnumSet.of(IntentStatus.Succeeded, IntentStatus.Failed, IntentStatus.TimedOut));

    private IntentStateMachine() {
    }

    public static boolean canMove(IntentStatus from, IntentStatus to) {
        return MOVES.getOrDefault(from, Set.of()).contains(to);
    }

    public static void requireMove(IntentStatus from, IntentStatus to) {
        if (!canMove(from, to)) {
            throw new IllegalTransitionException("A payment that is " + from + " cannot become " + to);
        }
    }

    public static Set<IntentStatus> nextStatuses(IntentStatus from) {
        return Set.copyOf(MOVES.getOrDefault(from, Set.of()));
    }
}