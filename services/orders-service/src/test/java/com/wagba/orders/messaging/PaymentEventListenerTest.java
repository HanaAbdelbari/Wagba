package com.wagba.orders.messaging;

import com.wagba.orders.messaging.PaymentResultHandler.Outcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentEventListenerTest {

    @Mock
    PaymentEventParser parser;
    @Mock
    PaymentResultHandler handler;

    PaymentEventListener listener;
    final Message message = new Message("{}".getBytes());
    final PaymentResult result = new PaymentResult(UUID.randomUUID(), PaymentResult.Type.SUCCEEDED, UUID.randomUUID(),
            UUID.randomUUID(), 16500L, "EGP", null, null, null);

    @BeforeEach
    void setUp() {
        listener = new PaymentEventListener(parser, handler, new long[]{0, 0}); // no real waiting in tests
    }

    @Test
    void aGoodEvent_isHandledOnce() {
        when(parser.parse(any())).thenReturn(Optional.of(result));
        when(handler.handle(result)).thenReturn(Outcome.CONFIRMED);

        assertThatCode(() -> listener.onMessage(message)).doesNotThrowAnyException();

        verify(handler, times(1)).handle(result);
    }

    @Test
    void anEventOfAnUnusedType_isDropped_withoutTouchingTheHandler() {
        when(parser.parse(any())).thenReturn(Optional.empty());

        assertThatCode(() -> listener.onMessage(message)).doesNotThrowAnyException();

        verifyNoInteractions(handler);
    }

    @Test
    void aTemporaryFailure_isRetried_andThenSucceeds() {
        when(parser.parse(any())).thenReturn(Optional.of(result));
        when(handler.handle(result))
                .thenThrow(new IllegalStateException("database blip"))
                .thenThrow(new IllegalStateException("database blip"))
                .thenReturn(Outcome.CONFIRMED);

        assertThatCode(() -> listener.onMessage(message)).doesNotThrowAnyException();

        verify(handler, times(3)).handle(result);
    }

    @Test
    void aFailureThatNeverEnds_isDeadLetteredAfterTheLastAttempt() {
        when(parser.parse(any())).thenReturn(Optional.of(result));
        when(handler.handle(result)).thenThrow(new IllegalStateException("still broken"));

        assertThatThrownBy(() -> listener.onMessage(message)).isInstanceOf(AmqpRejectAndDontRequeueException.class);

        verify(handler, times(3)).handle(result); // 1 try + 2 retries
    }

    @Test
    void anInvalidEvent_isDeadLetteredAtOnce_withoutTouchingTheHandler() {
        when(parser.parse(any())).thenThrow(new InvalidEventException("amountMinor must be a positive whole number"));

        assertThatThrownBy(() -> listener.onMessage(message)).isInstanceOf(AmqpRejectAndDontRequeueException.class);

        verifyNoInteractions(handler);
    }
}