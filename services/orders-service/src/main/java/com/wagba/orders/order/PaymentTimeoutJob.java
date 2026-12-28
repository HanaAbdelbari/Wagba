package com.wagba.orders.order;

import com.wagba.orders.common.CorrelationIdFilter;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

/**
 * Cancels the orders nobody paid for in time. Not transactional on purpose: every order is handled in its
 * own transaction by OrderExpiryProcessor, so one broken order cannot stop the others.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "wagba.payment-timeout", name = "enabled", havingValue = "true", matchIfMissing = true)
public class PaymentTimeoutJob {

    /** Never loop forever: a backlog that is still there after this many full batches waits for the next run. */
    static final int MAX_ROUNDS = 10;

    private final OrderRepository orders;
    private final OrderExpiryProcessor processor;
    private final Clock clock;
    private final int batchSize;

    public PaymentTimeoutJob(OrderRepository orders, OrderExpiryProcessor processor, Clock clock,
                             @Value("${wagba.payment-timeout.batch-size:100}") int batchSize) {
        if (batchSize < 1) {
            throw new IllegalStateException("wagba.payment-timeout.batch-size must be at least 1");
        }
        this.orders = orders;
        this.processor = processor;
        this.clock = clock;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${wagba.payment-timeout.interval-ms:60000}",
            initialDelayString = "${wagba.payment-timeout.initial-delay-ms:30000}")
    public void run() {
        try {
            sweep();
        } catch (RuntimeException e) {
            // for example the database is down: the next run tries again
            log.error("Payment timeout run failed: {}", e.toString());
        }
    }

    private void sweep() {
        int total = 0;
        for (int round = 0; round < MAX_ROUNDS; round++) {
            List<UUID> due = orders.findExpiredPaymentIds(clock.instant(), batchSize);
            int cancelled = 0;
            for (UUID id : due) {
                if (expireOne(id)) {
                    cancelled++;
                }
            }
            total += cancelled;
            // another round only when this one was full and made progress
            if (due.size() < batchSize || cancelled == 0) {
                break;
            }
        }
        if (total > 0) {
            log.info("Payment timeout: cancelled {} order(s) whose payment window expired", total);
        }
    }

    private boolean expireOne(UUID orderId) {
        String previous = MDC.get(CorrelationIdFilter.MDC_KEY);
        MDC.put(CorrelationIdFilter.MDC_KEY, UUID.randomUUID().toString()); // one id per order, for tracing
        try {
            return processor.expire(orderId);
        } catch (RuntimeException e) {
            log.error("Could not cancel the expired order {}: {}", orderId, e.toString());
            return false;
        } finally {
            if (previous == null) {
                MDC.remove(CorrelationIdFilter.MDC_KEY);
            } else {
                MDC.put(CorrelationIdFilter.MDC_KEY, previous);
            }
        }
    }
}