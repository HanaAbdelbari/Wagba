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
public class PaymentEventListener {

    private final PaymentEventParser parser;
    private final PaymentResultHandler handler;
    private final long[] backoffMs;

    public PaymentEventListener(PaymentEventParser parser, PaymentResultHandler handler,
                                @Value("${wagba.consumers.retry-backoff-ms:500,1500}") long[] backoffMs) {
        this.parser = parser;
        this.handler = handler;
        this.backoffMs = backoffMs;
    }

    @RabbitListener(queues = MessagingConfig.PAYMENT_EVENTS_QUEUE)
    public void onMessage(Message message) {
        Optional<PaymentResult> parsed;
        try {
            parsed = parser.parse(message.getBody());
        } catch (InvalidEventException e) {
            // retrying cannot fix a bad message: dead-letter it right away
            log.error("Dead-lettering an invalid payment event (messageId={}): {}",
                    message.getMessageProperties().getMessageId(), e.getMessage());
            throw new AmqpRejectAndDontRequeueException(e.getMessage(), e);
        }
        if (parsed.isEmpty()) {
            log.debug("Ignoring a payment event of a type this service does not use (messageId={})",
                    message.getMessageProperties().getMessageId());
            return;
        }
        PaymentResult result = parsed.get();

        // everything written while handling carries the correlation id of the original request
        String previous = MDC.get(CorrelationIdFilter.MDC_KEY);
        if (result.correlationId() != null) {
            MDC.put(CorrelationIdFilter.MDC_KEY, result.correlationId().toString());
        }
        try {
            handleWithRetry(result);
        } finally {
            if (previous == null) {
                MDC.remove(CorrelationIdFilter.MDC_KEY);
            } else {
                MDC.put(CorrelationIdFilter.MDC_KEY, previous);
            }
        }
    }

    private void handleWithRetry(PaymentResult result) {
        int maxAttempts = backoffMs.length + 1;
        for (int attempt = 1; ; attempt++) {
            try {
                PaymentResultHandler.Outcome outcome = handler.handle(result);
                log.info("Payment event {} ({} for order {}): {}", result.eventId(), result.type(),
                        result.orderId(), outcome);
                return;
            } catch (RuntimeException e) {
                if (attempt >= maxAttempts) {
                    log.error("Dead-lettering event {} after {} attempts", result.eventId(), maxAttempts, e);
                    throw new AmqpRejectAndDontRequeueException(
                            "Failed after " + maxAttempts + " attempts: " + e.getMessage(), e);
                }
                log.warn("Handling event {} failed (attempt {} of {}), retrying: {}",
                        result.eventId(), attempt, maxAttempts, e.toString());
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