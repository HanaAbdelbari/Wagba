package com.wagba.orders.order.dto;

import com.wagba.orders.order.Order;
import com.wagba.orders.order.OrderItem;
import com.wagba.orders.order.OrderStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** One row of the restaurant's list. Address and phone are in the details only. */
public record RestaurantOrderSummaryResponse(
        UUID id,
        Long orderNumber,
        OrderStatus status,
        String recipientName,
        String currency,
        long totalMinor,
        int itemCount,
        List<String> itemPreview,
        Instant paidAt,
        Instant createdAt,
        Instant updatedAt
) {
    private static final int PREVIEW_SIZE = 3;

    public static RestaurantOrderSummaryResponse from(Order o, List<OrderItem> lines) {
        Object recipient = o.getDeliveryAddress() == null ? null : o.getDeliveryAddress().get("recipientName");
        return new RestaurantOrderSummaryResponse(o.getId(), o.getOrderNumber(), o.getStatus(),
                recipient instanceof String s ? s : null, o.getCurrency(), o.getTotalMinor(),
                lines.stream().mapToInt(OrderItem::getQuantity).sum(),
                lines.stream().map(OrderItem::getItemName).distinct().limit(PREVIEW_SIZE).toList(),
                o.getPaidAt(), o.getCreatedAt(), o.getUpdatedAt());
    }
}