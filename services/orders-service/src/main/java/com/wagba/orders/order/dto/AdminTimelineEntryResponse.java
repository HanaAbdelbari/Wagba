package com.wagba.orders.order.dto;

import com.wagba.orders.order.OrderSource;
import com.wagba.orders.order.OrderStatus;
import com.wagba.orders.order.OrderStatusHistory;

import java.time.Instant;
import java.util.UUID;

public record AdminTimelineEntryResponse(OrderStatus fromStatus, OrderStatus toStatus, OrderSource source,
                                         UUID actorUserId, String reason, UUID correlationId, Instant at) {

    public static AdminTimelineEntryResponse from(OrderStatusHistory h) {
        return new AdminTimelineEntryResponse(h.getFromStatus(), h.getToStatus(), h.getSource(),
                h.getActorUserId(), h.getReason(), h.getCorrelationId(), h.getCreatedAt());
    }
}