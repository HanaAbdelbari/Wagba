package com.wagba.restaurants.messaging;

import com.wagba.restaurants.common.CorrelationIdFilter;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@ConditionalOnProperty(prefix = "wagba.consumers", name = "enabled", havingValue = "true", matchIfMissing = true)
//how to deal with messages
public class UserEventListener {

    private final UserStatusEventParser parser;
    private final UserStatusEventHandler handler;
    private final long[] backoffMs;

    public UserEventListener(UserStatusEventParser parser, UserStatusEventHandler handler,
                             @Value("${wagba.consumers.retry-backoff-ms:500,1500}") long[] backoffMs) {
        this.parser = parser;
        this.handler = handler;
        this.backoffMs = backoffMs;
    }

    @RabbitListener(queues = MessagingConfig.USER_EVENTS_QUEUE)
    public void onMessage(Message message) {
        UserStatusChange change;
        try {
            change = parser.parse(message.getBody());
        } catch (InvalidEventException e) {
            // retrying cannot fix a bad message: dead-letter it right away
            log.error("Dead-lettering an invalid event (messageId={}): {}",
                    message.getMessageProperties().getMessageId(), e.getMessage());
            throw new AmqpRejectAndDontRequeueException(e.getMessage(), e);
        }

        // the audit rows and events created while handling carry the same correlation id as the original request
        String previous = MDC.get(CorrelationIdFilter.MDC_KEY);
        if (change.correlationId() != null) {
            MDC.put(CorrelationIdFilter.MDC_KEY, change.correlationId().toString());
        }
        try {
            handleWithRetry(change);
        } finally {
            if (previous == null) {
                MDC.remove(CorrelationIdFilter.MDC_KEY);
            } else {
                MDC.put(CorrelationIdFilter.MDC_KEY, previous);
            }
        }
    }

    private void handleWithRetry(UserStatusChange change) {
        int maxAttempts = backoffMs.length + 1;
        for (int attempt = 1; ; attempt++) {
            try {
                UserStatusEventHandler.Outcome outcome = handler.handle(change);
                log.info("User event {} (user {}, version {}, suspended={}): {}",
                        change.eventId(), change.userId(), change.version(), change.suspended(), outcome);
                return;
            } catch (RuntimeException e) {
                if (attempt >= maxAttempts) {
                    log.error("Dead-lettering event {} after {} attempts", change.eventId(), maxAttempts, e);
                    throw new AmqpRejectAndDontRequeueException(
                            "Failed after " + maxAttempts + " attempts: " + e.getMessage(), e);
                }
                log.warn("Handling event {} failed (attempt {} of {}), retrying: {}",
                        change.eventId(), attempt, maxAttempts, e.toString());
                pause(backoffMs[attempt - 1]);
            }
        }
    }

    private static void pause(long millis) {
        if (millis <= 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AmqpRejectAndDontRequeueException("Interrupted while waiting to retry", e);
        }
    }
}