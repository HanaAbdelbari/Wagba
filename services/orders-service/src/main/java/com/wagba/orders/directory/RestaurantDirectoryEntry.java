package com.wagba.orders.directory;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/** Read-only here: rows are written by the restaurant event consumer (KAN-37). */
@Entity
@Immutable
@Table(name = "restaurant_directory")
@Getter
@NoArgsConstructor
public class RestaurantDirectoryEntry {

    @Id
    @Column(name = "restaurant_id")
    private UUID restaurantId;

    @Column(name = "owner_user_id", nullable = false)
    private UUID ownerUserId;

    @Column(nullable = false, length = 150)
    private String name;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, length = 3)
    private String currency;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(name = "accepting_orders", nullable = false)
    private boolean acceptingOrders;

    @Column(name = "owner_suspended", nullable = false)
    private boolean ownerSuspended;

    @Column(name = "source_version", nullable = false)
    private int sourceVersion;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}