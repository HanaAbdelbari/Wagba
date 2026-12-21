package com.wagba.orders.directory;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface RestaurantDirectoryRepository extends JpaRepository<RestaurantDirectoryEntry, UUID> {

    /** The ownership check of the restaurant dashboard. */
    boolean existsByRestaurantIdAndOwnerUserId(UUID restaurantId, UUID ownerUserId);

    List<RestaurantDirectoryEntry> findByOwnerUserId(UUID ownerUserId);

    /**
     * Inserts the restaurant or updates it, but only when the event is NEWER than what we know.
     * Returns 1 when something was written, 0 when the event was stale.
     * hasOwnerSuspended false means the event did not say: a new row gets false, an old row keeps its value.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
        INSERT INTO restaurant_directory (restaurant_id, owner_user_id, name, currency, status,
                                          accepting_orders, owner_suspended, source_version, updated_at)
        VALUES (:restaurantId, :ownerUserId, :name, :currency, :status, :acceptingOrders,
                CASE WHEN :hasOwnerSuspended THEN :ownerSuspended ELSE FALSE END, :version, now())
        ON CONFLICT (restaurant_id) DO UPDATE
           SET owner_user_id    = EXCLUDED.owner_user_id,
               name             = EXCLUDED.name,
               currency         = EXCLUDED.currency,
               status           = EXCLUDED.status,
               accepting_orders = EXCLUDED.accepting_orders,
               owner_suspended  = CASE WHEN :hasOwnerSuspended THEN EXCLUDED.owner_suspended
                                       ELSE restaurant_directory.owner_suspended END,
               source_version   = EXCLUDED.source_version,
               updated_at       = now()
         WHERE restaurant_directory.source_version < EXCLUDED.source_version
        """, nativeQuery = true)
    int upsertIfNewer(@Param("restaurantId") UUID restaurantId,
                      @Param("ownerUserId") UUID ownerUserId,
                      @Param("name") String name,
                      @Param("currency") String currency,
                      @Param("status") String status,
                      @Param("acceptingOrders") boolean acceptingOrders,
                      @Param("hasOwnerSuspended") boolean hasOwnerSuspended,
                      @Param("ownerSuspended") boolean ownerSuspended,
                      @Param("version") int version);
}