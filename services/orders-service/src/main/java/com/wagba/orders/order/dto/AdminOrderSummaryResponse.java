package com.wagba.orders.order.dto;

import com.wagba.orders.order.Order;
import com.wagba.orders.order.OrderStatus;

import java.time.Instant;
import java.util.UUID;

public record AdminOrderSummaryResponse(
        UUID id,
        Long orderNumber,
        OrderStatus status,
        UUID customerId,
        UUID restaurantId,
        String restaurantName,
        String currency,
        long totalMinor,
        Instant paidAt,
        Instant createdAt,
        Instant updatedAt
) {
    public static AdminOrderSummaryResponse from(Order o) {
        return new AdminOrderSummaryResponse(o.getId(), o.getOrderNumber(), o.getStatus(), o.getCustomerId(),
                o.getRestaurantId(), o.getRestaurantName(), o.getCurrency(), o.getTotalMinor(), o.getPaidAt(),
                o.getCreatedAt(), o.getUpdatedAt());
    }
}