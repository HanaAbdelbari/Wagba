package com.wagba.orders.directory;

import com.wagba.orders.common.RestaurantNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Who owns which restaurant, answered from the directory that restaurant-portal events keep up to date. */
@Component
@RequiredArgsConstructor
public class RestaurantAccess {

    private final RestaurantDirectoryRepository directory;

    public boolean owns(UUID userId, UUID restaurantId) {
        return directory.existsByRestaurantIdAndOwnerUserId(restaurantId, userId);
    }

    /** A restaurant of somebody else looks exactly like a missing one. */
    public void requireOwner(UUID userId, UUID restaurantId) {
        if (!owns(userId, restaurantId)) {
            throw new RestaurantNotFoundException();
        }
    }

    /** Approved, and its owner is not suspended: it may accept new orders. Unknown means not active. */
    public boolean isActive(UUID restaurantId) {
        return directory.findById(restaurantId)
                .map(r -> "Approved".equals(r.getStatus()) && !r.isOwnerSuspended())
                .orElse(false);
    }
}