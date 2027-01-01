package com.wagba.simulator.webhook;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WebhookEventRepository extends JpaRepository<WebhookEvent, UUID> {

    List<WebhookEvent> findByPaymentIntentIdOrderByCreatedAtAsc(UUID paymentIntentId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from WebhookEvent e where e.id = :id")
    Optional<WebhookEvent> findByIdForUpdate(@Param("id") UUID id);

    /** Notifications whose time to be sent has come. */
    @Query(value = """
            SELECT id FROM webhook_events
            WHERE status = 'Pending' AND next_attempt_at <= :now
            ORDER BY next_attempt_at
            LIMIT :limit
            """, nativeQuery = true)
    List<UUID> findDueIds(@Param("now") Instant now, @Param("limit") int limit);
}