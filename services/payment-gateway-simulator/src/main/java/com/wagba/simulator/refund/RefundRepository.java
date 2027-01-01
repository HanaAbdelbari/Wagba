package com.wagba.simulator.refund;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RefundRepository extends JpaRepository<Refund, UUID> {

    Optional<Refund> findByMerchantIdAndIdempotencyKey(UUID merchantId, String idempotencyKey);

    Optional<Refund> findByIdAndMerchantId(UUID id, UUID merchantId);

    List<Refund> findByPaymentIntentIdOrderByCreatedAtAsc(UUID paymentIntentId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Refund r where r.id = :id")
    Optional<Refund> findByIdForUpdate(@Param("id") UUID id);

    /** Delayed refunds whose time has come. */
    @Query(value = """
            SELECT id FROM refunds
            WHERE status = 'Pending' AND resolve_at <= :now
            ORDER BY resolve_at
            LIMIT :limit
            """, nativeQuery = true)
    List<UUID> findDueIds(@Param("now") Instant now, @Param("limit") int limit);
}