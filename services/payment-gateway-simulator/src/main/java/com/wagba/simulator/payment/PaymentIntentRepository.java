package com.wagba.simulator.payment;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentIntentRepository extends JpaRepository<PaymentIntent, UUID> {

    /** A repeated create finds its payment here. */
    Optional<PaymentIntent> findByMerchantIdAndIdempotencyKey(UUID merchantId, String idempotencyKey);

    /** A merchant only sees its own payments: somebody else's is simply not found. */
    Optional<PaymentIntent> findByIdAndMerchantId(UUID id, UUID merchantId);

    /** For every change: two things happening to one payment wait for each other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PaymentIntent p where p.id = :id")
    Optional<PaymentIntent> findByIdForUpdate(@Param("id") UUID id);

    /** Ids only, without a lock: each payment is then locked and checked again inside its own transaction. */
    @Query(value = """
            SELECT id FROM payment_intents
            WHERE status = 'Processing' AND resolve_at <= :now
            ORDER BY resolve_at
            LIMIT :limit
            """, nativeQuery = true)
    List<UUID> findDueIds(@Param("now") Instant now, @Param("limit") int limit);
}