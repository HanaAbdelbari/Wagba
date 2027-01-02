package com.wagba.simulator.payment;

import com.wagba.simulator.common.IllegalTransitionException;
import com.wagba.simulator.common.RefundNotAllowedException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentIntentTest {

    private static final Instant NOW = Instant.parse("2026-12-30T10:00:00Z");
    private static final Instant LATER = NOW.plusSeconds(30);

    private static PaymentIntent intent(IntentScenario scenario) {
        PaymentIntent p = new PaymentIntent();
        p.setMerchantId(UUID.randomUUID());
        p.setMerchantReference("attempt-1");
        p.setIdempotencyKey("key-12345678");
        p.setRequestHash("a".repeat(64));
        p.setAmountMinor(15000);
        p.setCurrency("EGP");
        p.setScenario(scenario);
        return p;
    }

    private static PaymentIntent paid() {
        PaymentIntent p = intent(IntentScenario.Success);
        p.succeed(NOW);
        return p;
    }

    /** The same rules the CHECK constraints of payment_intents enforce. */
    private static void assertDatabaseRules(PaymentIntent p) {
        assertThat(p.getStatus().isFinal()).as("resolved_at is set exactly for a final status")
                .isEqualTo(p.getResolvedAt() != null);
        boolean failed = p.getStatus() == IntentStatus.Failed || p.getStatus() == IntentStatus.TimedOut;
        if (!failed) {
            assertThat(p.getFailureCode()).as("failure code only on a failed payment").isNull();
            assertThat(p.getFailureMessage()).isNull();
        }
        if (p.getStatus() == IntentStatus.Processing && p.getScenario() != IntentScenario.NeverResolves) {
            assertThat(p.getResolveAt()).as("a processing payment has a time to be finished").isNotNull();
        }
        assertThat(p.getRefundedMinor()).isBetween(0L, p.getAmountMinor());
        if (p.getRefundedMinor() > 0) {
            assertThat(p.getStatus()).as("only a succeeded payment has refunds").isEqualTo(IntentStatus.Succeeded);
        }
    }

    private static void finish(PaymentIntent p, IntentStatus result) {
        switch (result) {
            case Succeeded -> p.succeed(NOW);
            case Failed -> p.fail("CARD_DECLINED", "Your card was declined", NOW);
            case TimedOut -> p.timeOut("TIMEOUT", "The bank did not answer", NOW);
            default -> throw new IllegalArgumentException(result.name());
        }
    }

    // ------------------------------------------------------------------------ states

    @Test
    void aNewIntent_startsUnfinishedAndNotRefunded() {
        PaymentIntent p = intent(IntentScenario.Success);

        assertThat(p.getStatus()).isEqualTo(IntentStatus.RequiresProcessing);
        assertThat(p.getResolveAt()).isNull();
        assertThat(p.getResolvedAt()).isNull();
        assertThat(p.getRefundedMinor()).isZero();
        assertThat(p.refundableMinor()).isEqualTo(15000);
        assertDatabaseRules(p);
    }

    @Test
    void startProcessing_setsTheStatusAndTheTimeToFinish() {
        PaymentIntent p = intent(IntentScenario.Delayed);

        p.startProcessing(LATER);

        assertThat(p.getStatus()).isEqualTo(IntentStatus.Processing);
        assertThat(p.getResolveAt()).isEqualTo(LATER);
        assertThat(p.getResolvedAt()).isNull();
    }

    @Test
    void theTimeToFinish_isRequired_exceptForAPaymentThatNeverResolves() {
        assertThatThrownBy(() -> intent(IntentScenario.Delayed).startProcessing(null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("time");
        assertThatThrownBy(() -> intent(IntentScenario.NeverResolves).startProcessing(LATER))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("never resolves");

        PaymentIntent never = intent(IntentScenario.NeverResolves);
        never.startProcessing(null);
        assertThat(never.getStatus()).isEqualTo(IntentStatus.Processing);
        assertThat(never.getResolveAt()).isNull();
        assertDatabaseRules(never);
    }

    @Test
    void aSuccess_finishesWithItsTime_andNoFailure() {
        PaymentIntent p = intent(IntentScenario.Success);

        p.succeed(NOW);

        assertThat(p.getStatus()).isEqualTo(IntentStatus.Succeeded);
        assertThat(p.getResolvedAt()).isEqualTo(NOW);
        assertThat(p.getFailureCode()).isNull();
        assertThat(p.getFailureMessage()).isNull();
    }

    @Test
    void aFailureAndATimeout_keepTheirReason_cutToTheColumnSizes() {
        PaymentIntent declined = intent(IntentScenario.Decline);
        declined.fail("  CARD_DECLINED  ", "x".repeat(500), NOW);
        assertThat(declined.getStatus()).isEqualTo(IntentStatus.Failed);
        assertThat(declined.getFailureCode()).isEqualTo("CARD_DECLINED");
        assertThat(declined.getFailureMessage()).hasSize(300);

        PaymentIntent silent = intent(IntentScenario.Timeout);
        silent.timeOut("c".repeat(200), "   ", NOW);
        assertThat(silent.getStatus()).isEqualTo(IntentStatus.TimedOut);
        assertThat(silent.getFailureCode()).hasSize(100);
        assertThat(silent.getFailureMessage()).isNull(); // a blank message is stored as nothing
    }

    @Test
    void aFailureNeedsACode() {
        for (String bad : new String[]{null, "", "   "}) {
            assertThatThrownBy(() -> intent(IntentScenario.Decline).fail(bad, "message", NOW))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("code");
            assertThatThrownBy(() -> intent(IntentScenario.Timeout).timeOut(bad, "message", NOW))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void aFinishedIntent_cannotChangeAnyMore() {
        for (IntentStatus result : List.of(IntentStatus.Succeeded, IntentStatus.Failed, IntentStatus.TimedOut)) {
            PaymentIntent p = intent(IntentScenario.Success);
            finish(p, result);

            assertThatThrownBy(() -> p.succeed(LATER)).isInstanceOf(IllegalTransitionException.class);
            assertThatThrownBy(() -> p.fail("X", "x", LATER)).isInstanceOf(IllegalTransitionException.class);
            assertThatThrownBy(() -> p.timeOut("X", "x", LATER)).isInstanceOf(IllegalTransitionException.class);
            assertThatThrownBy(() -> p.startProcessing(LATER)).isInstanceOf(IllegalTransitionException.class);
            assertThat(p.getStatus()).isEqualTo(result);
            assertThat(p.getResolvedAt()).isEqualTo(NOW); // the first result stays
        }
    }

    @Test
    void aProcessingIntent_cannotStartProcessingAgain() {
        PaymentIntent p = intent(IntentScenario.Delayed);
        p.startProcessing(LATER);

        assertThatThrownBy(() -> p.startProcessing(LATER.plusSeconds(10)))
                .isInstanceOf(IllegalTransitionException.class);
        assertThat(p.getResolveAt()).isEqualTo(LATER);
    }

    @Test
    void everyLegalPath_leavesTheRowSatisfyingTheDatabaseRules() {
        for (IntentScenario scenario : IntentScenario.values()) {
            for (IntentStatus result : List.of(IntentStatus.Succeeded, IntentStatus.Failed, IntentStatus.TimedOut)) {
                for (boolean viaProcessing : new boolean[]{false, true}) {
                    PaymentIntent p = intent(scenario);
                    assertDatabaseRules(p);
                    if (viaProcessing) {
                        p.startProcessing(scenario == IntentScenario.NeverResolves ? null : LATER);
                        assertDatabaseRules(p);
                    }
                    finish(p, result);

                    assertDatabaseRules(p);
                    assertThat(p.getStatus()).isEqualTo(result);
                }
            }
        }
    }

    // ----------------------------------------------------------------------- refunds

    @Test
    void refunds_areSetAsideAgainstWhatIsLeft() {
        PaymentIntent p = paid(); // 150.00

        p.reserveRefund(5000);
        assertThat(p.getRefundedMinor()).isEqualTo(5000);
        assertThat(p.refundableMinor()).isEqualTo(10000);
        assertDatabaseRules(p);

        p.reserveRefund(10000); // exactly what is left
        assertThat(p.refundableMinor()).isZero();
        assertDatabaseRules(p);

        assertThatThrownBy(() -> p.reserveRefund(1))
                .isInstanceOf(RefundNotAllowedException.class).hasMessageContaining("left to refund");
        assertThat(p.getRefundedMinor()).isEqualTo(15000);
    }

    @Test
    void aRefundMoreThanWhatIsLeft_isRefused_andNothingIsSetAside() {
        PaymentIntent p = paid();
        p.reserveRefund(14000);

        assertThatThrownBy(() -> p.reserveRefund(1001))
                .isInstanceOf(RefundNotAllowedException.class).hasMessageContaining("1000");
        assertThat(p.getRefundedMinor()).isEqualTo(14000);
    }

    @Test
    void onlyASucceededPayment_canBeRefunded_andTheAmountMustBePositive() {
        for (IntentStatus status : List.of(IntentStatus.Failed, IntentStatus.TimedOut)) {
            PaymentIntent p = intent(IntentScenario.Decline);
            finish(p, status);
            assertThatThrownBy(() -> p.reserveRefund(100))
                    .isInstanceOf(RefundNotAllowedException.class).hasMessageContaining("succeeded");
        }
        assertThatThrownBy(() -> intent(IntentScenario.Success).reserveRefund(100))
                .isInstanceOf(RefundNotAllowedException.class);

        PaymentIntent p = paid();
        assertThatThrownBy(() -> p.reserveRefund(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> p.reserveRefund(-5)).isInstanceOf(IllegalArgumentException.class);
        assertThat(p.getRefundedMinor()).isZero();
    }

    @Test
    void aFailedRefund_givesItsAmountBack_butNeverMoreThanWasSetAside() {
        PaymentIntent p = paid();
        p.reserveRefund(6000);

        p.releaseRefund(2500);
        assertThat(p.getRefundedMinor()).isEqualTo(3500);
        assertThat(p.refundableMinor()).isEqualTo(11500);

        assertThatThrownBy(() -> p.releaseRefund(3501)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> p.releaseRefund(0)).isInstanceOf(IllegalStateException.class);
        assertThat(p.getRefundedMinor()).isEqualTo(3500);
        assertDatabaseRules(p);
    }
}