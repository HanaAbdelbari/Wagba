package com.wagba.restaurants.owner;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface OwnerStatusRepository extends JpaRepository<OwnerStatus, UUID> {

    boolean existsByUserIdAndSuspendedTrue(UUID userId);

    /**
     * Records the status only if the event is newer than what we know.
     * Returns 1 when it was inserted or updated, 0 when the event was stale.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            INSERT INTO owner_statuses (user_id, suspended, source_version, updated_at)
            VALUES (:userId, :suspended, :version, now())
            ON CONFLICT (user_id) DO UPDATE
               SET suspended = EXCLUDED.suspended,
                   source_version = EXCLUDED.source_version,
                   updated_at = now()
             WHERE owner_statuses.source_version < EXCLUDED.source_version
            """, nativeQuery = true)
    int upsertIfNewer(@Param("userId") UUID userId,
                      @Param("suspended") boolean suspended,
                      @Param("version") int version);
}