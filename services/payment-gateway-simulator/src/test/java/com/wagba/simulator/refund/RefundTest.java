package com.wagba.simulator.refund;

import com.wagba.simulator.common.IllegalTransitionException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RefundTest {

    private static final Instant NOW = Instant.parse("2026-12-30T10:00:00Z");

    private static Refund refund() {
        Refund r = new Refund();
        r.setMerchantId(UUID.randomUUID());
        r.setPaymentIntentId(UUID.randomUUID());
        r.setIdempotencyKey("refund-key-1");
        r.setRequestHash("a".repeat(64));
        r.setAmountMinor(5000);
        r.setScenario(RefundScenario.Success);
        return r;
    }

    /** The same rules the CHECK constraints of refunds enforce. */
    private static void assertDatabaseRules(Refund r) {
        assertThat(r.getStatus().isFinal()).as("resolved_at is set exactly for a final status")
                .isEqualTo(r.getResolvedAt() != null);
        if (r.getStatus() != RefundStatus.Failed) {
            assertThat(r.getFailureCode()).isNull();
            assertThat(r.getFailureMessage()).isNull();
        }
    }

    @Test
    void aNewRefund_isPending() {
        Refund r = refund();

        assertThat(r.getStatus()).isEqualTo(RefundStatus.Pending);
        assertThat(r.getResolvedAt()).isNull();
        assertDatabaseRules(r);
    }

    @Test
    void aSuccessfulRefund_hasItsFinishTime_andNoFailure() {
        Refund r = refund();

        r.succeed(NOW);

        assertThat(r.getStatus()).isEqualTo(RefundStatus.Succeeded);
        assertThat(r.getResolvedAt()).isEqualTo(NOW);
        assertDatabaseRules(r);
    }

    @Test
    void aFailedRefund_keepsItsReason_cut_andNeedsACode() {
        Refund r = refund();
        r.fail("  INSUFFICIENT_FUNDS ", "m".repeat(400), NOW);

        assertThat(r.getStatus()).isEqualTo(RefundStatus.Failed);
        assertThat(r.getFailureCode()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(r.getFailureMessage()).hasSize(300);
        assertDatabaseRules(r);

        for (String bad : new String[]{null, "", "  "}) {
            assertThatThrownBy(() -> refund().fail(bad, "message", NOW)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void aFinishedRefund_cannotChange_andEveryOtherMoveIsRefused() {
        for (RefundStatus from : RefundStatus.values()) {
            for (RefundStatus to : RefundStatus.values()) {
                boolean expected = from == RefundStatus.Pending && to != RefundStatus.Pending;
                assertThat(RefundStateMachine.canMove(from, to)).as(from + ">" + to).isEqualTo(expected);
            }
        }
        Refund done = refund();
        done.succeed(NOW);
        assertThatThrownBy(() -> done.succeed(NOW.plusSeconds(5))).isInstanceOf(IllegalTransitionException.class);
        assertThatThrownBy(() -> done.fail("X", "x", NOW)).isInstanceOf(IllegalTransitionException.class);
        assertThat(done.getResolvedAt()).isEqualTo(NOW);

        Refund failed = refund();
        failed.fail("X", "x", NOW);
        assertThatThrownBy(() -> failed.succeed(NOW)).isInstanceOf(IllegalTransitionException.class);
    }

    @Test
    void aFailedRefund_isFinal_aNewOneMustBeAskedFor() {
        assertThatThrownBy(() -> RefundStateMachine.requireMove(RefundStatus.Failed, RefundStatus.Pending))
                .isInstanceOf(IllegalTransitionException.class)
                .hasMessageContaining("Failed").hasMessageContaining("Pending");
    }
}