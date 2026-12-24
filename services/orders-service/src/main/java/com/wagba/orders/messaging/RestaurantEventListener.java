package com.wagba.orders.messaging;

import com.wagba.orders.common.CorrelationIdFilter;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Slf4j
@Component
@ConditionalOnProperty(prefix = "wagba.consumers", name = "enabled", havingValue = "true", matchIfMissing = true)
public class RestaurantEventListener {

    private final RestaurantEventParser parser;
    private final RestaurantEventHandler handler;
    private final long[] backoffMs;

    public RestaurantEventListener(RestaurantEventParser parser, RestaurantEventHandler handler,
                                   @Value("${wagba.consumers.retry-backoff-ms:500,1500}") long[] backoffMs) {
        this.parser = parser;
        this.handler = handler;
        this.backoffMs = backoffMs;
    }

    @RabbitListener(queues = MessagingConfig.RESTAURANT_EVENTS_QUEUE)
    public void onMessage(Message message) {
        Optional<RestaurantChange> parsed;
        try {
            parsed = parser.parse(message.getBody());
        } catch (InvalidEventException e) {
            // retrying cannot fix a bad message: dead-letter it right away
            log.error("Dead-lettering an invalid restaurant event (messageId={}): {}",
                    message.getMessageProperties().getMessageId(), e.getMessage());
            throw new AmqpRejectAndDontRequeueException(e.getMessage(), e);
        }
        if (parsed.isEmpty()) {
            log.debug("Ignoring a restaurant event of a type this service does not use (messageId={})",
                    message.getMessageProperties().getMessageId());
            return;
        }
        RestaurantChange change = parsed.get();

        // everything written while handling carries the correlation id of the original request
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

    private void handleWithRetry(RestaurantChange change) {
        int maxAttempts = backoffMs.length + 1;
        for (int attempt = 1; ; attempt++) {
            try {
                RestaurantEventHandler.Outcome outcome = handler.handle(change);
                log.info("Restaurant event {} (restaurant {}, version {}): {}",
                        change.eventId(), change.restaurantId(), change.version(), outcome);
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