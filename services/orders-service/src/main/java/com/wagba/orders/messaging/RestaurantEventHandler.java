package com.wagba.orders.messaging;

import com.wagba.orders.directory.RestaurantDirectoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor

public class RestaurantEventHandler {

    public static final String CONSUMER_NAME = "orders-service.restaurant-events";

    public enum Outcome {APPLIED, STALE, DUPLICATE}

    private final ProcessedMessageRepository processedMessages;
    private final RestaurantDirectoryRepository directory;

    /**
     * ONE transaction: the "already processed" mark and the directory row commit together or not at all.
     * If the write fails, the mark is rolled back too, so the retry starts clean.
     */
    @Transactional
    public Outcome handle(RestaurantChange c) {
        // the same event delivered twice does nothing the second time
        if (processedMessages.insertIfAbsent(CONSUMER_NAME, c.eventId()) == 0) {
            return Outcome.DUPLICATE;
        }
        boolean knowsOwnerStatus = c.ownerSuspended() != null;
        int written = directory.upsertIfNewer(c.restaurantId(), c.ownerUserId(), c.name(), c.currency(), c.status(),
                c.acceptingOrders(), knowsOwnerStatus, knowsOwnerStatus && c.ownerSuspended(), c.version());
        // nothing written: an event older than (or as old as) what we already know
        return written == 0 ? Outcome.STALE : Outcome.APPLIED;
    }
}