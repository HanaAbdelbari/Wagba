package com.wagba.orders.order;

import com.wagba.orders.common.InvalidRequestException;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

/** The search of the admin. Every field is optional. from and to are whole days in UTC, both included. */
public record AdminOrderFilter(OrderStatus status, UUID restaurantId, UUID customerId, Long orderNumber,
                               LocalDate from, LocalDate to) {

    public AdminOrderFilter {
        if (from != null && to != null && from.isAfter(to)) {
            throw new InvalidRequestException("'from' must not be after 'to'");
        }
    }

    /** First moment of the 'from' day, or null. */
    public Instant fromInstant() {
        return from == null ? null : from.atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    /** First moment AFTER the 'to' day, or null. Use it with "less than". */
    public Instant toExclusive() {
        return to == null ? null : to.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
    }
}