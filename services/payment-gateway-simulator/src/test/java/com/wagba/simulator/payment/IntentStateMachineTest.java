package com.wagba.simulator.payment;

import com.wagba.simulator.common.IllegalTransitionException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IntentStateMachineTest {

    /** The complete rulebook, written out by hand. Anything not listed here must be refused. */
    private static final Set<String> ALLOWED = Set.of(
            "RequiresProcessing>Processing",
            "RequiresProcessing>Succeeded",
            "RequiresProcessing>Failed",
            "RequiresProcessing>TimedOut",
            "Processing>Succeeded",
            "Processing>Failed",
            "Processing>TimedOut");

    @Test
    void everyCombination_isAllowedExactlyWhenTheRulebookSaysSo() {
        List<String> mismatches = new ArrayList<>();
        for (IntentStatus from : IntentStatus.values()) {
            for (IntentStatus to : IntentStatus.values()) {
                boolean expected = ALLOWED.contains(from + ">" + to);
                if (IntentStateMachine.canMove(from, to) != expected) {
                    mismatches.add(from + ">" + to + " should be " + (expected ? "allowed" : "refused"));
                }
            }
        }
        assertThat(mismatches).isEmpty();
    }

    @Test
    void aFinalStatus_hasNoWayOut() {
        for (IntentStatus done : new IntentStatus[]{IntentStatus.Succeeded, IntentStatus.Failed, IntentStatus.TimedOut}) {
            assertThat(done.isFinal()).isTrue();
            assertThat(IntentStateMachine.nextStatuses(done)).isEmpty();
        }
        assertThat(IntentStatus.RequiresProcessing.isFinal()).isFalse();
        assertThat(IntentStatus.Processing.isFinal()).isFalse();
        assertThat(IntentStateMachine.nextStatuses(IntentStatus.Processing))
                .containsExactlyInAnyOrder(IntentStatus.Succeeded, IntentStatus.Failed, IntentStatus.TimedOut);
    }

    @Test
    void aRefusedMove_throwsAnExplainedError() {
        assertThatThrownBy(() -> IntentStateMachine.requireMove(IntentStatus.Succeeded, IntentStatus.Failed))
                .isInstanceOf(IllegalTransitionException.class)
                .hasMessageContaining("Succeeded").hasMessageContaining("Failed");
    }
}