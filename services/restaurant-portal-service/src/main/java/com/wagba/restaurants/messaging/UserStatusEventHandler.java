package com.wagba.restaurants.messaging;

import com.wagba.restaurants.audit.AuditService;
import com.wagba.restaurants.outbox.OutboxService;
import com.wagba.restaurants.owner.OwnerStatusRepository;
import com.wagba.restaurants.restaurant.Restaurant;
import com.wagba.restaurants.restaurant.RestaurantEventPayloads;
import com.wagba.restaurants.restaurant.RestaurantRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class UserStatusEventHandler {

    public static final String CONSUMER_NAME = "restaurant-portal.user-events";

    public enum Outcome {APPLIED, STALE, DUPLICATE}

    private final ProcessedMessageRepository processedMessages;
    private final OwnerStatusRepository ownerStatuses;
    private final RestaurantRepository restaurantRepository;
    private final AuditService auditService;
    private final OutboxService outboxService;

    /**
     * Everything below runs in ONE transaction: the "already processed" mark, the owner status
     * and the restaurant changes commit together or not at all. If anything fails, the mark is
     * rolled back too, so the retry starts clean.
     */
    @Transactional
    public Outcome handle(UserStatusChange change) {
        // the same event delivered twice does nothing the second time
        if (processedMessages.insertIfAbsent(CONSUMER_NAME, change.eventId()) == 0) {
            return Outcome.DUPLICATE;
        }
        // an event older than what we already know is consumed but ignored
        if (ownerStatuses.upsertIfNewer(change.userId(), change.suspended(), change.version()) == 0) {
            return Outcome.STALE;
        }

        String reason = change.suspended() ? "Owner account suspended" : "Owner account reactivated";
        for (Restaurant r : restaurantRepository.findByOwnerUserIdOrderByCreatedAtDesc(change.userId())) {
            if (r.isOwnerSuspended() == change.suspended()) {
                continue; // already in the right state
            }
            r.setOwnerSuspended(change.suspended());
            restaurantRepository.saveAndFlush(r); // flush first so the event carries the new version

            auditService.record(null, r.getId(), "Restaurant", r.getId(), "RESTAURANT_VISIBILITY_CHANGED",
                    Map.of("ownerSuspended", Map.of("before", String.valueOf(!change.suspended()),
                            "after", String.valueOf(change.suspended()))),
                    reason);
            outboxService.publish("Restaurant", r.getId(), RestaurantEventPayloads.version(r),
                    "RestaurantVisibilityChanged", RestaurantEventPayloads.visibility(r));
        }
        return Outcome.APPLIED;
    }
}