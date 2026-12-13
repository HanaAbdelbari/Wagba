package com.wagba.orders.order;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<Order, UUID>, JpaSpecificationExecutor<Order> {

    /** A retried POST /orders finds its order here. */
    Optional<Order> findByCustomerIdAndIdempotencyKey(UUID customerId, String idempotencyKey);

    /** Somebody else's order is simply not found. */
    Optional<Order> findByIdAndCustomerId(UUID id, UUID customerId);

    /** For every status change: two changes arriving together (a payment result and a cancel) wait for each other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.id = :id")
    Optional<Order> findByIdForUpdate(@Param("id") UUID id);

    /** Unpaid orders whose payment window is over. SKIP LOCKED: two instances never take the same row. */
    @Query(value = """
            SELECT * FROM orders
            WHERE status = 'PendingPayment' AND payment_expires_at <= :now
            ORDER BY payment_expires_at
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<Order> lockExpiredPayments(@Param("now") Instant now, @Param("limit") int limit);
}