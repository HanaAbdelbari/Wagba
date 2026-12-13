package com.wagba.orders.directory;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface RestaurantDirectoryRepository extends JpaRepository<RestaurantDirectoryEntry, UUID> {

    /** The ownership check of the restaurant dashboard. */
    boolean existsByRestaurantIdAndOwnerUserId(UUID restaurantId, UUID ownerUserId);

    List<RestaurantDirectoryEntry> findByOwnerUserId(UUID ownerUserId);
}