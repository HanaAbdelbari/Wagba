package com.wagba.orders.quote;

import com.wagba.orders.quote.CircuitBreaker.State;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class CircuitBreakerTest {

    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-13T10:00:00Z"));
    private final CircuitBreaker breaker = new CircuitBreaker(3, Duration.ofSeconds(30), clock);

    private void fail(int times) {
        for (int i = 0; i < times; i++) {
            assertThat(breaker.tryAcquire()).isTrue();
            breaker.recordFailure();
        }
    }

    @Test
    void aNewBreaker_letsCallsThrough() {
        assertThat(breaker.state()).isEqualTo(State.CLOSED);
        assertThat(breaker.tryAcquire()).isTrue();
    }

    @Test
    void itOpensAfterTheThresholdOfFailuresInARow() {
        fail(2);
        assertThat(breaker.state()).isEqualTo(State.CLOSED);
        assertThat(breaker.tryAcquire()).isTrue();
        breaker.recordFailure(); // the third

        assertThat(breaker.state()).isEqualTo(State.OPEN);
        assertThat(breaker.tryAcquire()).isFalse();
    }

    @Test
    void aSuccess_resetsTheCountOfFailures() {
        fail(2);
        assertThat(breaker.tryAcquire()).isTrue();
        breaker.recordSuccess();
        fail(2);

        assertThat(breaker.state()).isEqualTo(State.CLOSED); // 2 + 2 failures, but never 3 in a row
    }

    @Test
    void itStaysOpenUntilTheOpenTimeHasPassed() {
        fail(3);

        clock.advance(Duration.ofSeconds(29));
        assertThat(breaker.tryAcquire()).isFalse();

        clock.advance(Duration.ofSeconds(1));
        assertThat(breaker.tryAcquire()).isTrue();
        assertThat(breaker.state()).isEqualTo(State.HALF_OPEN);
    }

    @Test
    void whileTesting_onlyOneTrialCallIsAllowed() {
        fail(3);
        clock.advance(Duration.ofSeconds(30));

        assertThat(breaker.tryAcquire()).isTrue();  // the trial
        assertThat(breaker.tryAcquire()).isFalse(); // everybody else keeps waiting
        assertThat(breaker.tryAcquire()).isFalse();
    }

    @Test
    void aSuccessfulTrial_closesTheBreaker_andTheCountStartsAgain() {
        fail(3);
        clock.advance(Duration.ofSeconds(30));
        assertThat(breaker.tryAcquire()).isTrue();
        breaker.recordSuccess();

        assertThat(breaker.state()).isEqualTo(State.CLOSED);
        assertThat(breaker.tryAcquire()).isTrue();
        assertThat(breaker.tryAcquire()).isTrue();
        fail(2);
        assertThat(breaker.state()).isEqualTo(State.CLOSED); // it needs 3 fresh failures again
    }

    @Test
    void aFailedTrial_opensItAgainForAFullPeriod() {
        fail(3);
        clock.advance(Duration.ofSeconds(30));
        assertThat(breaker.tryAcquire()).isTrue();
        breaker.recordFailure();

        assertThat(breaker.state()).isEqualTo(State.OPEN);
        assertThat(breaker.tryAcquire()).isFalse();
        clock.advance(Duration.ofSeconds(30));
        assertThat(breaker.tryAcquire()).isTrue();
    }

    @Test
    void aLateAnswerFromBeforeItOpened_isIgnored() {
        assertThat(breaker.tryAcquire()).isTrue(); // a slow call starts while everything is fine
        fail(3);                                   // meanwhile three others fail and the breaker opens

        breaker.recordSuccess();                   // the slow call finally succeeds

        assertThat(breaker.state()).isEqualTo(State.OPEN); // it must not close the breaker
    }
}