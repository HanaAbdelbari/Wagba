package com.wagba.orders.order;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentTimeoutJobTest {

    private static final Instant NOW = Instant.parse("2026-12-26T10:00:00Z");
    private static final int BATCH = 2;

    @Mock
    OrderRepository orders;
    @Mock
    OrderExpiryProcessor processor;

    PaymentTimeoutJob job;
    final UUID a = UUID.randomUUID();
    final UUID b = UUID.randomUUID();
    final UUID c = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        job = new PaymentTimeoutJob(orders, processor, Clock.fixed(NOW, ZoneOffset.UTC), BATCH);
    }

    @Test
    void whenNothingIsDue_nothingIsTried() {
        when(orders.findExpiredPaymentIds(NOW, BATCH)).thenReturn(List.of());

        job.run();

        verifyNoInteractions(processor);
        verify(orders, times(1)).findExpiredPaymentIds(NOW, BATCH);
    }

    @Test
    void everyExpiredOrder_isHandled_andAFullBatchTriggersAnotherRound() {
        when(orders.findExpiredPaymentIds(NOW, BATCH)).thenReturn(List.of(a, b)).thenReturn(List.of(c));
        when(processor.expire(any())).thenReturn(true);

        job.run();

        verify(processor).expire(a);
        verify(processor).expire(b);
        verify(processor).expire(c);
        verify(orders, times(2)).findExpiredPaymentIds(NOW, BATCH); // 2nd round was not full: stop
    }

    @Test
    void oneBrokenOrder_doesNotStopTheOthers() {
        when(orders.findExpiredPaymentIds(NOW, BATCH)).thenReturn(List.of(a, b)).thenReturn(List.of());
        when(processor.expire(a)).thenThrow(new IllegalStateException("database hiccup"));
        when(processor.expire(b)).thenReturn(true);

        assertThatCode(() -> job.run()).doesNotThrowAnyException();

        verify(processor).expire(a);
        verify(processor).expire(b);
    }

    @Test
    void aBatchThatIsNotFull_endsTheRun() {
        when(orders.findExpiredPaymentIds(NOW, BATCH)).thenReturn(List.of(a));
        when(processor.expire(a)).thenReturn(true);

        job.run();

        verify(orders, times(1)).findExpiredPaymentIds(NOW, BATCH);
    }

    @Test
    void aFullBatchThatMadeNoProgress_endsTheRun_insteadOfLoopingForever() {
        when(orders.findExpiredPaymentIds(NOW, BATCH)).thenReturn(List.of(a, b));
        when(processor.expire(any())).thenReturn(false); // for example both were paid a moment ago

        job.run();

        verify(orders, times(1)).findExpiredPaymentIds(NOW, BATCH);
    }

    @Test
    void aHugeBacklog_isLimitedToAFewRoundsPerRun() {
        when(orders.findExpiredPaymentIds(NOW, BATCH)).thenReturn(List.of(a, b));
        when(processor.expire(any())).thenReturn(true);

        job.run();

        verify(orders, times(PaymentTimeoutJob.MAX_ROUNDS)).findExpiredPaymentIds(NOW, BATCH);
    }

    @Test
    void everyOrderGetsItsOwnCorrelationId_andItIsRemovedAfterwards() {
        List<String> seen = new ArrayList<>();
        when(orders.findExpiredPaymentIds(NOW, BATCH)).thenReturn(List.of(a, b));
        when(processor.expire(any())).thenAnswer(inv -> {
            seen.add(MDC.get("correlationId"));
            return false;
        });

        job.run();

        assertThat(seen).hasSize(2).doesNotContainNull().doesNotHaveDuplicates();
        seen.forEach(id -> assertThat(UUID.fromString(id)).isNotNull());
        assertThat(MDC.get("correlationId")).isNull();
    }

    @Test
    void aFailingQuery_isLoggedNotThrown_soTheNextRunCanTryAgain() {
        when(orders.findExpiredPaymentIds(NOW, BATCH)).thenThrow(new IllegalStateException("database is down"));

        assertThatCode(() -> job.run()).doesNotThrowAnyException();

        verifyNoInteractions(processor);
    }

    @Test
    void aBatchSizeBelowOne_isRefusedAtStartup() {
        assertThatThrownBy(() -> new PaymentTimeoutJob(orders, processor, Clock.systemUTC(), 0))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("batch-size");
    }
}