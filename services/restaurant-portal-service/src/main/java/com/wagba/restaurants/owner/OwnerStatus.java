package com.wagba.restaurants.owner;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

import java.time.Instant;
import java.util.UUID;

/** Read-only here: rows are written by the upsert in OwnerStatusRepository. */
@Entity
@Immutable
@Table(name = "owner_statuses")
@Getter
@NoArgsConstructor
public class OwnerStatus {

    @Id
    @Column(name = "user_id")
    private UUID userId;

    @Column(nullable = false)
    private boolean suspended;

    @Column(name = "source_version", nullable = false)
    private int sourceVersion;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}