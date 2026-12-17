package com.wagba.orders.order.dto;

import com.wagba.orders.order.OrderSource;
import com.wagba.orders.order.OrderStatus;
import com.wagba.orders.order.OrderStatusHistory;

import java.time.Instant;

/** The customer's view of a status change: who made it is shown as a role, never as a user id. */
public record TimelineEntryResponse(OrderStatus fromStatus, OrderStatus toStatus, OrderSource source,
                                    String reason, Instant at) {

    public static TimelineEntryResponse from(OrderStatusHistory h) {
        return new TimelineEntryResponse(h.getFromStatus(), h.getToStatus(), h.getSource(), h.getReason(),
                h.getCreatedAt());
    }
}